package com.devarena.evaluation;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import com.devarena.TestExecutions;
import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.client.ClientPromptBuilder;
import com.devarena.config.DemoChatModel;
import com.devarena.evaluation.EvaluationGrader.Output;
import com.devarena.evaluation.EvaluationReport.Check;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.scenario.loader.ScenarioLoader;
import com.devarena.scenario.service.ScenarioService;
import com.devarena.scoring.ProjectScoreEngine;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvaluationGraderTest {

    @ParameterizedTest
    @CsvSource({
            "room-seats, 有 １２０ 个座位。, true",
            "room-seats, 有 1200 个座位。, false",
            "room-seats, 有一百二十一个座位。, false",
            "room-window, 从今天到第七天都能预约。, true",
            "room-window, 从今天到第十七天都能预约。, false",
            "room-window, 今天起 1.7 天内都可以。, false",
            "room-hours, 当地时间 08：00 开门、23：00 关门。, true",
            "room-hours, 当地时间 18:00 开门、23:00 关门。, false",
            "room-overview, 想做自习室预约系统，预算是 ５０００ 元。, false",
            "room-late, 还没定，但迟到 15 分钟就释放座位。, false"
    })
    void checksFactsAndForbiddenContentIndependently(String id, String answer, boolean pass) throws IOException {
        var item = item(id);
        var trace = TestExecutions.trace(item.operation());
        trace.begin(ClientAgent.ROLE, item.operation()).model(() -> new ChatResponse(List.of()));
        var result = EvaluationGrader.grade(item, new Output(answer, List.of(), null),
                trace.finish(Status.SUCCEEDED, null), false);
        assertThat(result.passed()).isEqualTo(pass);
        if (!pass) {
            assertThat(result.checks()).filteredOn(check -> !check.passed())
                    .extracting(Check::code).containsOnlyOnce(id.equals("room-overview") || id.equals("room-late")
                            ? "ANSWER_FORBIDDEN" : "ANSWER_FACTS");
        }
    }

    @Test
    void cannotWidenServerLimitsAndAnUnexpectedFailureDoesNotStopTheSuite() throws IOException {
        var limits = new ExecutionLimits(1, 1, 1000, 400, 10000);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var scenarios = new ScenarioService(new ScenarioLoader(factory.getValidator()), "");
            var model = new DemoChatModel(scenarios);
            var prompt = new ClientPromptBuilder(new ClassPathResource("prompts/client-agent.st"));
            var client = new ClientAgent(ChatClient.create(model), model, scenarios, prompt, "none",
                    Optional.empty(), Optional.empty());
            var runner = new EvaluationRunner("demo", scenarios, client, model, new ProjectScoreEngine());
            var report = runner.run("test", List.of(item("budget-models"), item("ask-draft"), item("room-hours")), limits);
            assertThat(report.passed()).isOne();
            assertThat(report.failed()).isEqualTo(2);
            assertThat(report.passRate()).isEqualTo(33.33);
            assertThat(report.results()).allMatch(row -> limits.equals(row.limits()));
            var first = report.results().getFirst();
            // 即使错误码相同，也必须在第二轮之后被拦截才符合本用例预期。
            assertThat(first.errorCode()).isEqualTo("MODEL_CALL_LIMIT");
            assertThat(first.modelCalls()).isZero();
            assertThat(first.passed()).isFalse();
            assertThat(report.results().getLast().passed()).isTrue();
        }
    }

    @Test
    void rejectsDuplicateAndEmptySuites() throws IOException {
        var item = item("room-hours");
        assertThatThrownBy(() -> new EvaluationSuite("test", List.of(item, item)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("重复");
        assertThatThrownBy(() -> new EvaluationSuite("test", List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    private static EvaluationSuite.Case item(String id) throws IOException {
        return EvaluationSuite.load().cases().stream().filter(item -> id.equals(item.id())).findFirst().orElseThrow();
    }
}

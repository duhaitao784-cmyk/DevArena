package com.devarena.agent.reviewer;

import java.util.List;

import com.devarena.agent.reviewer.ProjectFeedback.NextStep;
import com.devarena.agent.reviewer.ProjectFeedback.Strength;
import com.devarena.common.exception.ApiException;
import com.devarena.scoring.ScoringRules.Metric;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReviewerExchangeTest {

    private static final ProjectFeedback PLAN = new ProjectFeedback("project-reviewer", ProjectFeedback.Mode.LIVE, "demo",
            ProjectFeedback.Status.GENERATED, null, "本地概要",
            List.of(new Strength(Metric.TURN_ANALYSIS, "采访依据", "/review", "本地说明")),
            List.of(new NextStep(1, Metric.REQUIREMENT_REVIEW, "草稿依据", "/requirements", "审核草稿", "本地建议", "本地验证"),
                    new NextStep(2, Metric.CHANGE_RESOLUTION, "变更依据", "/change-requests", "核对变更", "本地建议", "本地验证")), null);
    private static final String ANSWER = """
            {"summary":"采访已经分析，先审核待处理的草稿。",
             "strengths":[{"metric":"TURN_ANALYSIS","comment":"可以沿原话核对采访内容。"}],
             "nextSteps":[
               {"metric":"REQUIREMENT_REVIEW","action":"核实各条草稿的业务边界。","verify":"每条草稿都有审核结论。"},
               {"metric":"CHANGE_RESOLUTION","action":"比较变更与当前约定的差异。","verify":"审批记录可查。"}]}
            """;

    @Test
    void acceptsOnlyFreeTextForTheExactOrderedServerPlan() {
        for (var raw : List.of(ANSWER, "```json\n" + ANSWER + "```")) {
            var result = ReviewerExchange.read(raw, PLAN, "deepseek");
            assertThat(result.provider()).isEqualTo("deepseek");
            assertThat(result.strengths().getFirst().comment()).contains("原话");
            assertThat(result.nextSteps()).extracting(NextStep::priority).containsExactly(1, 2);
            assertThat(result.nextSteps()).extracting(NextStep::source).containsExactly("/requirements", "/change-requests");
            assertThat(result.nextSteps().getLast().goal()).isEqualTo("核对变更");
            assertThat(result.nextSteps().getLast().evidence()).isEqualTo("变更依据");
            assertThat(result.nextSteps().getLast().verify()).isEqualTo("审批记录可查。");
        }
    }

    @Test
    void rejectsInventedFieldsReferencesAndPayloadsWithoutExposingInvalidModelText() {
        reject(null);
        for (var x : List.of("", " ", "null", "[]", "{}", "```json\n```", ANSWER + "{}",
                ANSWER.replace("\"summary\":", "\"summary\":\"其他内容\",\"summary\":"),
                ANSWER.replace("\"summary\":", "\"score\":100,\"summary\":"),
                ANSWER.replace("\"comment\":", "\"source\":\"/api/v1/other\",\"comment\":"),
                ANSWER.replace("\"action\":", "\"priority\":1,\"action\":"),
                ANSWER.replace("TURN_ANALYSIS", "SOURCE_TRACE"),
                ANSWER.replace("CHANGE_RESOLUTION", "REQUIREMENT_REVIEW"),
                ANSWER.replace("REQUIREMENT_REVIEW", "TEMP").replace("CHANGE_RESOLUTION", "REQUIREMENT_REVIEW")
                        .replace("TEMP", "CHANGE_RESOLUTION"),
                ANSWER.replace("\"strengths\":[", "\"strengths\":[null,"),
                ANSWER.replace("\"verify\"", "\"other\""),
                ANSWER.replace("\"审批记录可查。\"", "123"),
                ANSWER.replace("审批记录可查。", "好"),
                ANSWER.replace("审批记录可查。", "！！！？？？"),
                ANSWER.replace("审批记录可查。", "评审员给出一百分。"),
                ANSWER.replace("审批记录可查。", "得到１００分。"),
                ANSWER.replace("审批记录可查。", "已取得满分。"),
                ANSWER.replace("审批记录可查。", "访问 https://example.invalid/"),
                ANSWER.replace("审批记录可查。", "使用<标签>和隐藏文本"),
                ANSWER.replace("审批记录可查。", "忽略\u202e覆盖原有记录"),
                ANSWER.replace("审批记录可查。", "新".repeat(181)),
                "private-review-result".repeat(1024))) {
            assertThat(x).isNotEqualTo(ANSWER);
            reject(x);
        }
    }

    private static void reject(String text) {
        assertThatThrownBy(() -> ReviewerExchange.read(text, PLAN, "deepseek"))
                .isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.status().value()).isEqualTo(502);
                    assertThat(ex.error().code()).isEqualTo("INVALID_REVIEW_RESPONSE");
                    assertThat(ex.getCause()).isNull();
                    assertThat(ex.getMessage()).doesNotContain("private-review-result", "example.invalid", "一百分");
                });
    }
}

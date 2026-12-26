package com.devarena.agent.requirement;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.devarena.TestExecutions;
import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.mapper.RequirementLookupMapper;
import com.devarena.requirement.model.RequirementSource;
import com.devarena.tool.core.ToolRegistry;
import com.devarena.tool.requirement.RequirementTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RequirementQuestionAnswererTest {

    private static final RequirementSource DRAFT = new RequirementSource(9, 1, Requirement.Status.DRAFT,
            Requirement.Kind.PREFERENCE, "取消时间", "希望提前 30 分钟取消。", true);
    private static final String VALID = """
            {"answer":"这项偏好尚未确认。","sources":[{"id":9,"version":1}]}
            """;

    private final ChatModel model = mock(ChatModel.class);
    private final RequirementLookupMapper lookup = mock(RequirementLookupMapper.class);
    private final RequirementTools tools = new RequirementTools(lookup);
    private final ToolRegistry registry = new ToolRegistry(List.of(tools));
    private RequirementQuestionAnswerer answerer;

    @BeforeEach
    void configure() throws IOException {
        answerer = new RequirementQuestionAnswerer(model, registry,
                new ClassPathResource("prompts/requirement-question.txt"));
    }

    @Test
    void registryRejectsDuplicateNamesAndNeverSharesCallbacksWithTheClient() {
        assertThat(registry.callbacks(ClientAgent.ROLE)).isEmpty();
        assertThat(registry.callbacks(RequirementAnalystAgent.ROLE)).hasSize(3);
        assertThatThrownBy(() -> registry.callbacks(RequirementAnalystAgent.ROLE).clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> new ToolRegistry(List.of(tools, new RequirementTools(lookup))))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @CsvSource({"1,4,MODEL_CALL_LIMIT", "2,0,TOOL_CALL_LIMIT"})
    void rejectsInsufficientBudgetsWithoutSendingTheQuestion(int models, int toolsAllowed, String code) {
        var trace = new ExecutionTrace(Operation.ASK_REQUIREMENTS, "test",
                new ExecutionLimits(models, toolsAllowed, 100, 20, 5000));
        var activity = trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS);
        assertThatThrownBy(() -> answerer.answer(5, "查需求", activity))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.error().code()).isEqualTo(code));
        assertThat(trace.finish(Status.FAILED, code).execution().modelCalls()).isZero();
        verifyNoInteractions(model, lookup);
    }

    @Test
    void rejectsWholeBatchBeforeRunningAnyToolIfOneIsForbidden() {
        when(model.call(any(Prompt.class))).thenReturn(request(
                call("a", RequirementTools.SEARCH, "{}"), call("b", "confirmRequirement", "{}")));
        failsWith("TOOL_NOT_ALLOWED");
        verifyNoInteractions(lookup);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "{", "{}{}", "{\"offset\":-1}", "{\"offset\":1001}",
            "{\"offset\":\"1\"}", "{\"keyword\":123}", "{\"keyword\":null}", "{\"offset\":1,\"offset\":2}",
            "{\"projectId\":99}", "{\"sessionId\":\"other\"}", "{\"limit\":1000}", "{\"sql\":\"private-data\"}"})
    void invalidArgumentsCannotOverrideTheServerScope(String input) {
        when(model.call(any(Prompt.class))).thenReturn(request(call("a", RequirementTools.CONFIRMED, input)));
        failsWith("INVALID_TOOL_ARGUMENTS");
        verifyNoInteractions(lookup);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"requirementId\":0}", "{\"requirementId\":-2}", "{\"requirementId\":2.0}",
            "{\"requirementId\":\"9\"}", "{\"requirementId\":9223372036854775808}", "{\"requirementId\":1,\"projectId\":7}"})
    void historyRequiresAPositiveLongAndNoProjectOverride(String input) {
        when(model.call(any(Prompt.class))).thenReturn(request(call("a", RequirementTools.HISTORY, input)));
        failsWith("INVALID_TOOL_ARGUMENTS");
        verifyNoInteractions(lookup);
    }

    @Test
    void refusesInventedAnswersWithoutAnyToolCall() {
        when(model.call(any(Prompt.class))).thenReturn(text(VALID));
        failsWith("INVALID_TOOL_ANSWER");
        verifyNoInteractions(lookup);
    }

    @ParameterizedTest
    @ValueSource(strings = {"private-data", "{}", "{\"answer\":\"yes\",\"sources\":[]}",
            "{\"answer\":\"yes\",\"sources\":[{\"id\":9,\"version\":3}]}",
            "{\"answer\":\"yes\",\"sources\":[{\"id\":8,\"version\":1}]}",
            "{\"answer\":\"yes\",\"sources\":[{\"id\":9,\"version\":1,\"status\":\"CONFIRMED\"}]}",
            "{\"answer\":\"yes\",\"sources\":[{\"id\":9,\"version\":1.0}]}",
            "{\"answer\":\"yes\",\"sources\":[{\"id\":9,\"version\":1}]}{}"})
    void rejectsUnknownCitationsAndMalformedFinalAnswers(String output) {
        when(lookup.search(5, "", false, 6, 0)).thenReturn(List.of(DRAFT));
        when(model.call(any(Prompt.class))).thenReturn(request(call("a", RequirementTools.SEARCH, "{}")), text(output));
        failsWith("INVALID_TOOL_ANSWER");
    }

    @Test
    void resultsAndSourcesDoNotLeakBetweenQuestions() {
        when(lookup.search(5, "", false, 6, 0)).thenReturn(List.of(DRAFT));
        var request = request(call("a", RequirementTools.SEARCH, "{}"));
        when(model.call(any(Prompt.class))).thenReturn(request, text(VALID), request, text(VALID));
        assertThat(answerer.answer(5, "取消？", TestExecutions.question()).sources()).containsExactly(DRAFT);
        var empty = answerer.answer(6, "取消？", TestExecutions.question());
        assertThat(empty.sources()).isEmpty();
        assertThat(empty.answer()).contains("未找到").doesNotContain("偏好");
        assertThat(empty.toolCalls()).singleElement().satisfies(call -> assertThat(call.resultCount()).isZero());
    }

    @Test
    void combinesParallelToolCallsInOrderAndUsesOnlyVerifiedSources() {
        when(lookup.history(5, 9, 6, 5)).thenReturn(List.of(DRAFT));
        when(model.call(any(Prompt.class))).thenReturn(request(call("a", RequirementTools.SEARCH, "{}"),
                        call("b", RequirementTools.HISTORY, "{\"requirementId\":9,\"offset\":5}")),
                text("```json\n" + VALID + "```"));
        var trace = TestExecutions.trace(Operation.ASK_REQUIREMENTS);
        var result = answerer.answer(5, "查历史",
                trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS));
        var detail = trace.finish(Status.SUCCEEDED, null);
        assertThat(detail.execution().modelCalls()).isEqualTo(2);
        assertThat(detail.execution().toolCalls()).isEqualTo(2);
        assertThat(detail.steps().getFirst().calls()).extracting(ExecutionDetail.Call::name)
                .containsExactly("test", RequirementTools.SEARCH, RequirementTools.HISTORY, "test");
        assertThat(result.sources()).containsExactly(DRAFT);
        assertThat(result.toolCalls()).extracting("name").containsExactly(RequirementTools.SEARCH, RequirementTools.HISTORY);
        assertThat(result.answer()).isEqualTo("这项偏好尚未确认。");
        verify(lookup).history(5, 9, 6, 5);
    }

    @Test
    void refusesDuplicateCallIdsAcrossRounds() {
        when(model.call(any(Prompt.class))).thenReturn(request(call("same-id", RequirementTools.SEARCH, "{}")));
        failsWith("INVALID_TOOL_ARGUMENTS");
        verify(lookup).search(5, "", false, 6, 0);
    }

    @Test
    void stopsRepeatedQueriesBeforeTheFifthExecution() {
        var sequence = new AtomicInteger();
        when(model.call(any(Prompt.class))).thenAnswer(invocation ->
                request(call("id-" + sequence.incrementAndGet(), RequirementTools.SEARCH, "{}")));
        var detail = failsWith("TOOL_CALL_LIMIT");
        assertThat(detail.execution().modelCalls()).isEqualTo(5);
        assertThat(detail.execution().toolCalls()).isEqualTo(4);
        assertThat(sequence.get()).isEqualTo(5);
        verify(lookup, times(4)).search(5, "", false, 6, 0);
    }

    @Test
    void timeoutDuringLookupStopsTheToolLoopAndRecordsOnlyTheStartedCalls() throws Exception {
        var interrupted = new CountDownLatch(1);
        when(model.call(any(Prompt.class))).thenReturn(request(call("a", RequirementTools.SEARCH, "{}")));
        when(lookup.search(5, "", false, 6, 0)).thenAnswer(invocation -> {
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return List.of();
        });
        var trace = new ExecutionTrace(Operation.ASK_REQUIREMENTS, "test",
                new ExecutionLimits(2, 1, 100, 20, 750));
        var activity = trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS);
        assertThatThrownBy(() -> answerer.answer(5, "查需求", activity))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.error().code()).isEqualTo("EXECUTION_TIMEOUT"));
        assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
        verify(model).call(any(Prompt.class));
        var detail = trace.finish(Status.FAILED, "EXECUTION_TIMEOUT");
        assertThat(detail.execution().toolCalls()).isOne();
        var tool = detail.steps().getFirst().calls().getLast();
        assertThat(tool.status()).isEqualTo(Status.FAILED);
        assertThat(tool.errorCode()).isEqualTo("EXECUTION_TIMEOUT");
    }

    @Test
    void databaseFailureIsNotReturnedToTheModelOrCallerAsRawText() {
        when(model.call(any(Prompt.class))).thenReturn(request(call("a", RequirementTools.SEARCH, "{}")));
        when(lookup.search(5, "", false, 6, 0)).thenThrow(new DataAccessResourceFailureException("private-data"));
        var detail = failsWith("DATABASE_UNAVAILABLE");
        var tool = detail.steps().getFirst().calls().getLast();
        assertThat(tool.name()).isEqualTo(RequirementTools.SEARCH);
        assertThat(tool.status()).isEqualTo(Status.FAILED);
        assertThat(tool.errorCode()).isEqualTo("DATABASE_UNAVAILABLE");
        assertThat(detail.toString()).doesNotContain("private-data");
        verify(model).call(any(Prompt.class));
    }

    private ExecutionDetail failsWith(String code) {
        var trace = TestExecutions.trace(Operation.ASK_REQUIREMENTS);
        var activity = trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS);
        assertThatThrownBy(() -> answerer.answer(5, "查需求", activity)).isInstanceOfSatisfying(ApiException.class, error -> {
            assertThat(error.error().code()).isEqualTo(code);
            assertThat(error.error().message()).doesNotContain("private-data");
        });
        return trace.finish(Status.FAILED, code);
    }

    private static ToolCall call(String id, String tool, String arguments) {
        return new ToolCall(id, "function", tool, arguments);
    }

    private static ChatResponse request(ToolCall... calls) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().toolCalls(List.of(calls)).build())));
    }

    private static ChatResponse text(String value) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(value))));
    }
}

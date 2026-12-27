package com.devarena;

import java.util.List;
import java.util.concurrent.TimeoutException;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.store.ExecutionStore;
import com.devarena.execution.store.InMemoryExecutionStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletResponse;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

class ExecutionMonitorTest {

    private static final ExecutionFilter ALL = new ExecutionFilter(null, null, null);
    private final ChatSession session = new ChatSession("room", "study-room");
    private final InMemoryExecutionStore records = new InMemoryExecutionStore();
    private final ExecutionMonitor monitor = new ExecutionMonitor(records, "deepseek", TestExecutions.LIMITS);

    @Test
    void takesOnlyTheLastValidCumulativeUsageAndSeparatesConcurrentStreams() {
        var responses = Flux.range(1, 30).flatMap(i -> {
            var response = new MockHttpServletResponse();
            var chat = new ChatSession("s" + i, "study-room");
            return monitor.stream(chat, response, trace -> trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT)
                    .stream(() -> Flux.just(chunk(1, 1), chunk(i, 2), chunk(-1, 2),
                                    TestExecutions.streamEnd("stop"), new ChatResponse(List.of()))
                            .publishOn(Schedulers.parallel())))
                    .thenMany(Flux.just(response.getHeader(ExecutionMonitor.HEADER)));
        }).collectList().block();
        assertThat(responses).hasSize(30).doesNotHaveDuplicates();
        for (int i = 1; i <= 30; i++) {
            var filter = new ExecutionFilter(Operation.STREAM_CHAT, Status.SUCCEEDED, "s" + i);
            var details = records.list(null, filter, 0, 2);
            assertThat(details).hasSize(1);
            var row = details.getFirst();
            assertThat(responses).contains(row.executionId());
            assertThat(row.modelCalls()).isOne();
            assertThat(row.totalTokens()).isEqualTo(i + 2);
        }
        var totals = records.summary(null, ALL);
        assertThat(totals.reportedCalls()).isEqualTo(30);
        assertThat(totals.totalTokens()).isEqualTo(525);
    }

    @ParameterizedTest
    @CsvSource({
            "content_filter,stop,MODEL_STREAM_INCOMPLETE",
            "tool_calls,stop,MODEL_STREAM_INCOMPLETE",
            "stop,unknown,MODEL_STREAM_INCOMPLETE",
            "length,stop,OUTPUT_TOKEN_LIMIT",
            "stop,length,OUTPUT_TOKEN_LIMIT"
    })
    void normalFinishCannotHideAnAbnormalSignal(String first, String second, String expected) {
        var response = new MockHttpServletResponse();
        var stream = monitor.stream(session, response, trace -> trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT)
                .stream(() -> Flux.just(chunk(3, 1), TestExecutions.streamEnd(first), TestExecutions.streamEnd(second))));
        StepVerifier.create(stream).expectNext("x")
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ApiException.class,
                        api -> assertThat(api.error().code()).isEqualTo(expected)))
                .verify();
        var detail = records.detail(null, response.getHeader(ExecutionMonitor.HEADER));
        assertThat(detail.execution().errorCode()).isEqualTo(expected);
        assertThat(detail.execution().totalTokens()).isEqualTo(4);
        assertThat(detail.steps().getFirst().calls().getFirst().status()).isEqualTo(Status.FAILED);
    }

    @Test
    void textAfterAStopInvalidatesTheStreamEvenWithoutAnotherFinishReason() {
        var response = new MockHttpServletResponse();
        var stream = monitor.stream(session, response, trace -> trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT)
                .stream(() -> Flux.just(chunk(3, 1), TestExecutions.streamEnd("stop"), chunk(3, 2))));
        StepVerifier.create(stream.then())
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ChatException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("MODEL_STREAM_INCOMPLETE")))
                .verify();
        var detail = records.detail(null, response.getHeader(ExecutionMonitor.HEADER));
        assertThat(detail.execution().status()).isEqualTo(Status.FAILED);
        assertThat(detail.execution().totalTokens()).isEqualTo(5);
    }

    @Test
    void zeroUsagePlaceholderAfterStopDoesNotReplaceActualUsage() {
        var response = new MockHttpServletResponse();
        var zeroUsage = new ChatResponse(List.of(),
                ChatResponseMetadata.builder().usage(new DefaultUsage(0, 0)).build());
        var stream = new ExecutionMonitor(records, "openai", TestExecutions.LIMITS).stream(session, response,
                trace -> trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT)
                        .stream(() -> Flux.just(chunk(7, 4), TestExecutions.streamEnd("stop"), zeroUsage)));
        StepVerifier.create(stream).expectNext("x").verifyComplete();
        var detail = records.detail(null, response.getHeader(ExecutionMonitor.HEADER));
        assertThat(detail.execution().reportedCalls()).isOne();
        assertThat(detail.execution().totalTokens()).isEqualTo(11);
    }

    @Test
    void cancellationFinalizesTheUnfinishedCallWithItsLastReportedUsage() {
        var store = mock(ExecutionStore.class);
        var response = new MockHttpServletResponse();
        var stream = new ExecutionMonitor(store, "openai", TestExecutions.LIMITS).stream(session, response,
                trace -> trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT)
                        .stream(() -> Flux.just(chunk(5, 1)).concatWith(Flux.never())));
        StepVerifier.create(stream).expectNext("x").thenCancel().verify();
        var saved = ArgumentCaptor.forClass(ExecutionDetail.class);
        verify(store, timeout(3000)).save(saved.capture(), isNull());
        var detail = saved.getValue();
        assertThat(detail.execution().executionId()).isEqualTo(response.getHeader(ExecutionMonitor.HEADER));
        assertThat(detail.execution().status()).isEqualTo(Status.CANCELLED);
        assertThat(detail.execution().totalTokens()).isEqualTo(6);
        assertThat(detail.steps().getFirst().calls().getFirst().status()).isEqualTo(Status.CANCELLED);
    }

    @Test
    void timeoutPreservesTheSafeCodeAndSkipsUnreportedUsage() {
        var response = new MockHttpServletResponse();
        var failure = ChatException.modelFailure(new TimeoutException("private-text"));
        StepVerifier.create(monitor.stream(session, response, trace -> trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT)
                        .stream(() -> Flux.error(failure))))
                .expectErrorSatisfies(error -> assertThat(error).isSameAs(failure)).verify();
        var result = records.detail(null, response.getHeader(ExecutionMonitor.HEADER));
        assertThat(result.execution().errorCode()).isEqualTo("MODEL_TIMEOUT");
        assertThat(result.execution().status()).isEqualTo(Status.FAILED);
        assertThat(result.execution().modelCalls()).isOne();
        assertThat(result.steps().getFirst().calls().getFirst().errorCode()).isEqualTo("MODEL_TIMEOUT");
        assertThat(records.summary(null, ALL).totalTokens()).isNull();
        assertThat(result.toString()).doesNotContain("private-text");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void telemetryOutageCannotReplaceABusinessResultOrExposeSql(CapturedOutput output) {
        var unavailable = mock(ExecutionStore.class);
        doThrow(new DataAccessResourceFailureException("private-sql")).when(unavailable).save(any(), isNull());
        var recorder = new ExecutionMonitor(unavailable, "none", TestExecutions.LIMITS);
        var response = new MockHttpServletResponse();
        String result = recorder.run(Operation.CHAT, response, trace -> {
            trace.bind(session);
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThatThrownBy(() -> recorder.run(Operation.CHAT, new MockHttpServletResponse(), trace -> {
            trace.bind(session);
            throw ChatException.busy();
        })).isInstanceOfSatisfying(ChatException.class, e -> assertThat(e.error().code()).isEqualTo("SESSION_BUSY"));
        StepVerifier.create(recorder.stream(session, new MockHttpServletResponse(), trace -> Flux.just("ok")))
                .expectNext("ok").verifyComplete();
        assertThat(output.getAll()).contains(response.getHeader(ExecutionMonitor.HEADER)).doesNotContain("private-sql");
    }

    @Test
    void keepsOnlyTheMostRecentHundredAndIgnoresUnboundRequests() {
        var invalid = new MockHttpServletResponse();
        assertThatThrownBy(() -> monitor.run(Operation.CHAT, invalid, trace -> {
            throw ApiException.invalid("unbound");
        })).isInstanceOf(ApiException.class);
        assertThat(invalid.containsHeader(ExecutionMonitor.HEADER)).isFalse();
        assertThat(records.summary(null, ALL).executionCount()).isZero();
        var ids = Flux.range(1, 101).map(i -> monitor.run(Operation.CHAT, new MockHttpServletResponse(), trace -> {
            trace.bind(session);
            trace.begin(ClientAgent.ROLE, Operation.CHAT).skip();
            return trace.id();
        })).collectList().block();
        assertThat(records.summary(null, ALL).skippedCount()).isEqualTo(100);
        assertThat(records.list(null, ALL, 0, 1).getFirst().executionId()).isEqualTo(ids.getLast());
        assertThat(records.list(null, ALL, 99, 1).getFirst().executionId()).isEqualTo(ids.get(1));
        assertThatThrownBy(() -> records.detail(null, ids.getFirst())).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.error().code()).isEqualTo("EXECUTION_NOT_FOUND"));
    }

    private static ChatResponse chunk(int input, int output) {
        var data = ChatResponseMetadata.builder().usage(new DefaultUsage(input, output)).build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage("x"))), data);
    }
}

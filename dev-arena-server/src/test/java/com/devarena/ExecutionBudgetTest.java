package com.devarena;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.execution.model.ExecutionTrace;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExecutionBudgetTest {

    @Test
    void rolesShareOneAllowanceAndRejectedCallsNeverStart() {
        var trace = new ExecutionTrace(Operation.INTERVIEW, "deepseek", new ExecutionLimits(1, 4, 30, 20, 5000));
        var first = trace.begin(ClientAgent.ROLE, Operation.CHAT);
        var invoked = new AtomicInteger();
        first.model(() -> {
            invoked.incrementAndGet();
            return new ChatResponse(List.of());
        });
        var analyst = trace.begin(RequirementAnalystAgent.ROLE, Operation.EXTRACT_REQUIREMENTS);
        assertThatThrownBy(() -> analyst.model(() -> {
            invoked.incrementAndGet();
            return chunk(10, 5);
        })).isInstanceOfSatisfying(ApiException.class, error -> assertCode(error, "MODEL_CALL_LIMIT"));
        trace.analysisFailed("MODEL_CALL_LIMIT");
        var result = trace.finish(Status.SUCCEEDED, null);
        assertThat(result.execution().status()).isEqualTo(Status.PARTIAL);
        assertThat(result.execution().modelCalls()).isOne();
        assertThat(result.execution().totalTokens()).isNull();
        assertThat(result.steps().getLast().calls()).isEmpty();
        assertThat(invoked).hasValue(1);
    }

    @Test
    void cumulativeStreamUsageIsChargedOnceAndExactExhaustionAllowsTheCurrentAnswer() {
        var trace = new ExecutionTrace(Operation.STREAM_CHAT, "deepseek", new ExecutionLimits(3, 2, 30, 20, 5000));
        var agent = trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT);
        assertThat(agent.outputOptions().build().getMaxTokens()).isEqualTo(20);
        StepVerifier.create(agent.stream(() -> Flux.just(chunk(8, 1), chunk(12, 5), chunk(12, 5),
                        TestExecutions.streamEnd("stop"))))
                .expectNext("x", "x", "x").verifyComplete();
        assertThat(agent.outputOptions().build().getMaxTokens()).isEqualTo(13);
        assertThat(agent.content(() -> chunk(8, 5))).isEqualTo("x");
        assertThatThrownBy(agent::outputOptions)
                .isInstanceOfSatisfying(ApiException.class, e -> assertCode(e, "TOKEN_BUDGET_EXCEEDED"));
        var info = trace.finish(Status.SUCCEEDED, null).execution();
        assertThat(info.totalTokens()).isEqualTo(30);
        assertThat(info.modelCalls()).isEqualTo(2);
    }

    @Test
    void stopsStreamingAtTheAbsoluteDeadlineEvenIfChunksKeepArriving() {
        var trace = new ExecutionTrace(Operation.STREAM_CHAT, "deepseek", new ExecutionLimits(1, 1, 50, 8, 2500));
        var agent = trace.begin(ClientAgent.ROLE, Operation.STREAM_CHAT);
        StepVerifier.withVirtualTime(() -> agent.stream(() -> Flux.interval(Duration.ofSeconds(1))
                        .map(i -> chunk(8, i.intValue() + 1))))
                .thenAwait(Duration.ofSeconds(3)).expectNext("x", "x")
                .expectErrorSatisfies(error -> assertCode(error, "EXECUTION_TIMEOUT"))
                .verify(Duration.ofSeconds(5));
        var result = trace.finish(Status.FAILED, "EXECUTION_TIMEOUT");
        assertThat(result.execution().totalTokens()).isEqualTo(10);
        assertThat(result.steps().getFirst().calls().getFirst().status()).isEqualTo(Status.FAILED);
    }

    @Test
    void cancelsBlockingModelWhenTheDeadlineExpires() throws InterruptedException {
        var trace = new ExecutionTrace(Operation.CHAT, "deepseek", new ExecutionLimits(1, 0, 30, 15, 350));
        var agent = trace.begin(ClientAgent.ROLE, Operation.CHAT);
        var interrupted = new CountDownLatch(1);
        assertThatThrownBy(() -> agent.model(() -> {
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return chunk(8, 5);
        })).isInstanceOfSatisfying(ApiException.class, e -> assertCode(e, "EXECUTION_TIMEOUT"));
        assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(trace.finish(Status.FAILED, "EXECUTION_TIMEOUT").execution().modelCalls()).isOne();
    }

    @Test
    void disabledToolsAndOverlongResponsesAreRejectedEvenIfProviderIgnoresOptions() {
        var trace = new ExecutionTrace(Operation.ASK_REQUIREMENTS, "deepseek", new ExecutionLimits(2, 0, 30, 4, 5000));
        var agent = trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS);
        var tool = mock(ToolCallback.class);
        when(tool.getToolDefinition()).thenReturn(mock(ToolDefinition.class));
        assertThatThrownBy(() -> agent.timed(tool).call("{}"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertCode(e, "TOOL_CALL_LIMIT"));
        verify(tool, never()).call("{}");
        assertThatThrownBy(() -> agent.model(() -> chunk(10, 5)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertCode(e, "OUTPUT_TOKEN_LIMIT"));
        var detail = trace.finish(Status.FAILED, "OUTPUT_TOKEN_LIMIT");
        assertThat(detail.execution().totalTokens()).isEqualTo(15);
        assertThat(detail.execution().toolCalls()).isZero();
    }

    private static ChatResponse chunk(int input, int output) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage("x"))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(input, output)).build());
    }

    private static void assertCode(Throwable error, String expected) {
        assertThat(error).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.error().code()).isEqualTo(expected));
    }
}

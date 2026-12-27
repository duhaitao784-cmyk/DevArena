package com.devarena;

import java.time.Duration;
import java.util.List;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.service.ChatStore;
import com.devarena.execution.model.AgentActivity;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.orchestration.AgentRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import static com.devarena.TestExecutions.trace;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatServiceTest {

    private final ClientAgent agent = mock(ClientAgent.class);
    private final ChatStore store = mock(ChatStore.class);
    private ChatService service;
    private final ChatSession first = new ChatSession("a", "study-room");
    private final ChatSession other = new ChatSession("b", "tea-shop");
    private final ChatTurn firstTurn = ChatTurn.empty(first);
    private final ChatTurn otherTurn = ChatTurn.empty(other);

    @BeforeEach
    void loadHistory() {
        when(agent.role()).thenReturn(ClientAgent.ROLE);
        service = new ChatService(new AgentRegistry(List.of(agent)), store);
        when(store.load(first)).thenReturn(firstTurn);
        when(store.load(other)).thenReturn(otherTurn);
    }

    @Test
    void interviewReturnsOnlyTheSequenceConfirmedByStorage() {
        when(agent.execute(eq(new ClientAgent.Context(firstTurn, "问候")), any(AgentActivity.class)))
                .thenReturn("你好");
        when(store.save(firstTurn, "问候", "你好"))
                .thenThrow(new DataAccessResourceFailureException("write failed")).thenReturn(12L);
        assertThatThrownBy(() -> service.interview(first, "问候", false, trace(Operation.INTERVIEW)))
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(service.interview(first, "问候", false, trace(Operation.INTERVIEW)))
                .isEqualTo(new ChatService.InterviewReply("你好", 12L));
    }

    @Test
    void concurrentTurnIsRejectedUntilStreamIsCancelled() {
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "first")), any(AgentActivity.class)))
                .thenReturn(Flux.never());
        when(agent.execute(eq(new ClientAgent.Context(otherTurn, "hi")), any(AgentActivity.class)))
                .thenReturn("other");
        when(agent.execute(eq(new ClientAgent.Context(firstTurn, "next")), any(AgentActivity.class)))
                .thenReturn("ok");

        StepVerifier.create(service.stream(first, "first", trace(Operation.STREAM_CHAT)))
                .then(() -> {
                    assertThatThrownBy(() -> service.chat(first, "next", trace(Operation.CHAT)))
                            .isInstanceOfSatisfying(ChatException.class,
                                    ex -> assertThat(ex.error().code()).isEqualTo("SESSION_BUSY"));
                    assertThat(service.chat(other, "hi", trace(Operation.CHAT))).isEqualTo("other");
                })
                .thenCancel()
                .verify();
        assertThat(service.chat(first, "next", trace(Operation.CHAT))).isEqualTo("ok");
    }

    @Test
    void stalledStreamTimesOutAndReleasesSession() {
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "hi")), any(AgentActivity.class)))
                .thenReturn(Flux.never());
        when(agent.execute(eq(new ClientAgent.Context(firstTurn, "retry")), any(AgentActivity.class)))
                .thenReturn("ok");
        StepVerifier.withVirtualTime(() -> service.stream(first, "hi", trace(Operation.STREAM_CHAT)))
                .thenAwait(Duration.ofSeconds(61))
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ChatException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("MODEL_TIMEOUT")))
                .verify();
        assertThat(service.chat(first, "retry", trace(Operation.CHAT))).isEqualTo("ok");
    }

    @Test
    void emptyModelResponsesAreFailures() {
        when(agent.execute(eq(new ClientAgent.Context(firstTurn, "hi")), any(AgentActivity.class)))
                .thenReturn(null);
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "hi")), any(AgentActivity.class)))
                .thenReturn(Flux.empty());
        assertThatThrownBy(() -> service.chat(first, "hi", trace(Operation.CHAT))).isInstanceOf(ChatException.class);
        StepVerifier.create(service.stream(first, "hi", trace(Operation.STREAM_CHAT)))
                .expectError(ChatException.class).verify();
        verify(store, never()).save(any(), anyString(), anyString());
    }

    @Test
    void partialErrorCancellationAndBlankDeltasNeverSaveMessages() {
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "cancel")), any(AgentActivity.class)))
                .thenReturn(Flux.concat(Flux.just("片段"), Flux.never()));
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "fail")), any(AgentActivity.class)))
                .thenReturn(Flux.concat(Flux.just("片段"),
                        Flux.error(new IllegalStateException("private provider error"))));
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "blank")), any(AgentActivity.class)))
                .thenReturn(Flux.just(" ", "\n"));
        StepVerifier.create(service.stream(first, "cancel", trace(Operation.STREAM_CHAT)))
                .expectNext("片段").thenCancel().verify();
        StepVerifier.create(service.stream(first, "fail", trace(Operation.STREAM_CHAT)))
                .expectNext("片段").expectError(ChatException.class).verify();
        StepVerifier.create(service.stream(first, "blank", trace(Operation.STREAM_CHAT)))
                .expectNext(" ", "\n")
                .expectError(ChatException.class).verify();
        verify(store, never()).save(any(), anyString(), anyString());
    }

    @Test
    void writeFailureIsNotReportedAsModelFailureAndReleasesTheSession() {
        when(agent.stream(eq(new ClientAgent.Context(firstTurn, "hello")), any(AgentActivity.class)))
                .thenReturn(Flux.just("回", "答"));
        doThrow(new DataAccessResourceFailureException("private database error"))
                .when(store).save(firstTurn, "hello", "回答");
        StepVerifier.create(service.stream(first, "hello", trace(Operation.STREAM_CHAT)))
                .expectNext("回", "答")
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ApiException.class, ex -> {
                    assertThat(ex.error().code()).isEqualTo("DATABASE_UNAVAILABLE");
                    assertThat(ex.error().message()).doesNotContain("private");
                })).verify();
        when(agent.execute(eq(new ClientAgent.Context(firstTurn, "next")), any(AgentActivity.class)))
                .thenReturn("ok");
        assertThat(service.chat(first, "next", trace(Operation.CHAT))).isEqualTo("ok");
        verify(store).save(firstTurn, "next", "ok");
    }
}

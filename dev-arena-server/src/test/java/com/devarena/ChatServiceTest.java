package com.devarena;

import java.time.Duration;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.service.ChatService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ChatServiceTest {

    private final ClientAgent agent = mock(ClientAgent.class);
    private final ChatService service = new ChatService(agent);
    private final ChatSession first = new ChatSession("a", "study-room");
    private final ChatSession other = new ChatSession("b", "tea-shop");

    @Test
    void concurrentTurnIsRejectedUntilStreamIsCancelled() {
        when(agent.stream(first, "first")).thenReturn(Flux.never());
        when(agent.reply(other, "hi")).thenReturn("other");
        when(agent.reply(first, "next")).thenReturn("ok");

        StepVerifier.create(service.stream(first, "first"))
                .then(() -> {
                    assertThatThrownBy(() -> service.chat(first, "next"))
                            .isInstanceOfSatisfying(ChatException.class,
                                    ex -> assertThat(ex.error().code()).isEqualTo("SESSION_BUSY"));
                    assertThat(service.chat(other, "hi")).isEqualTo("other");
                })
                .thenCancel()
                .verify();
        assertThat(service.chat(first, "next")).isEqualTo("ok");
    }

    @Test
    void stalledStreamTimesOutAndReleasesSession() {
        when(agent.stream(first, "hi")).thenReturn(Flux.never());
        when(agent.reply(first, "retry")).thenReturn("ok");
        StepVerifier.withVirtualTime(() -> service.stream(first, "hi"))
                .thenAwait(Duration.ofSeconds(61))
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ChatException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("MODEL_TIMEOUT")))
                .verify();
        assertThat(service.chat(first, "retry")).isEqualTo("ok");
    }

    @Test
    void emptyModelResponsesAreFailures() {
        when(agent.reply(first, "hi")).thenReturn(null);
        when(agent.stream(first, "hi")).thenReturn(Flux.empty());
        assertThatThrownBy(() -> service.chat(first, "hi")).isInstanceOf(ChatException.class);
        StepVerifier.create(service.stream(first, "hi")).expectError(ChatException.class).verify();
    }
}

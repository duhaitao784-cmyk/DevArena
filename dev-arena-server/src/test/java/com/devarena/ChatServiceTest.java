package com.devarena;

import java.time.Duration;

import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ChatException;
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

    @Test
    void concurrentTurnIsRejectedUntilStreamIsCancelled() {
        when(agent.stream("a", "first")).thenReturn(Flux.never());
        when(agent.reply("b", "hi")).thenReturn("other");
        when(agent.reply("a", "next")).thenReturn("ok");

        StepVerifier.create(service.stream("a", "first"))
                .then(() -> {
                    assertThatThrownBy(() -> service.chat("a", "next"))
                            .isInstanceOfSatisfying(ChatException.class,
                                    ex -> assertThat(ex.error().code()).isEqualTo("SESSION_BUSY"));
                    assertThat(service.chat("b", "hi")).isEqualTo("other");
                })
                .thenCancel()
                .verify();
        assertThat(service.chat("a", "next")).isEqualTo("ok");
    }

    @Test
    void stalledStreamTimesOutAndReleasesSession() {
        when(agent.stream("a", "hi")).thenReturn(Flux.never());
        when(agent.reply("a", "retry")).thenReturn("ok");
        StepVerifier.withVirtualTime(() -> service.stream("a", "hi"))
                .thenAwait(Duration.ofSeconds(61))
                .expectErrorSatisfies(error -> assertThat(error).isInstanceOfSatisfying(ChatException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("MODEL_TIMEOUT")))
                .verify();
        assertThat(service.chat("a", "retry")).isEqualTo("ok");
    }

    @Test
    void emptyModelResponsesAreFailures() {
        when(agent.reply("a", "hi")).thenReturn(null);
        when(agent.stream("a", "hi")).thenReturn(Flux.empty());
        assertThatThrownBy(() -> service.chat("a", "hi")).isInstanceOf(ChatException.class);
        StepVerifier.create(service.stream("a", "hi")).expectError(ChatException.class).verify();
    }
}

package com.devarena;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.service.ChatSessionService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=tea-shop"})
@ActiveProfiles("demo")
class ChatSessionServiceTest {

    @Autowired
    ChatSessionService bindings;

    @Autowired
    SessionService sessions;

    @Test
    void defaultOnlyAppliesToNewSessionsAndBindingHasTheSameLifetimeAsHistory() {
        String id = "custom-default";
        assertThat(bindings.resolve(id, null).scenarioId()).isEqualTo("tea-shop");
        assertThat(sessions.findById(id).metadata()).containsEntry(ChatSession.SCENARIO_ID, "tea-shop");
        sessions.delete(id);
        assertThat(bindings.resolve(id, "study-room").scenarioId()).isEqualTo("study-room");
        assertThat(bindings.resolve(id, null).scenarioId()).isEqualTo("study-room");
    }

    @Test
    void unknownScenarioDoesNotCreateAnEmptySession() {
        assertThatThrownBy(() -> bindings.resolve("invalid", "unknown-scenario"))
                .isInstanceOfSatisfying(ChatException.class,
                        ex -> assertThat(ex.error().code()).isEqualTo("SCENARIO_NOT_FOUND"));
        assertThat(sessions.findById("invalid")).isNull();
    }

    @Test
    void onlyOneScenarioWinsConcurrentFirstUse() throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tea = executor.submit(() -> selectAtBarrier(start, "tea-shop"));
            var room = executor.submit(() -> selectAtBarrier(start, "study-room"));
            var results = List.of(tea.get(5, TimeUnit.SECONDS), room.get(5, TimeUnit.SECONDS));
            String boundId = bindings.resolve("race", null).scenarioId();
            assertThat(boundId).isIn("study-room", "tea-shop");
            assertThat(results).containsExactlyInAnyOrder(boundId, "SESSION_SCENARIO_MISMATCH");
        }
    }

    private String selectAtBarrier(CyclicBarrier start, String scenarioId) throws Exception {
        start.await(3, TimeUnit.SECONDS);
        try {
            return bindings.resolve("race", scenarioId).scenarioId();
        } catch (ChatException ex) {
            return ex.error().code();
        }
    }
}

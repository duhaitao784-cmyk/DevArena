package com.devarena;

import java.util.ArrayList;
import java.util.List;

import com.devarena.agent.client.ClientAgent;
import com.devarena.agent.core.Agent;
import com.devarena.agent.core.AgentRole;
import com.devarena.execution.model.AgentActivity;
import com.devarena.orchestration.AgentRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRegistryTest {

    @Test
    void sortsPublicMetadataAndLooksUpOnlyTheExpectedRole() {
        var first = new EchoAgent(role("first"));
        var second = new EchoAgent(role("second"));
        var registry = new AgentRegistry(List.of(second, first));

        assertThat(registry.list()).extracting(AgentRole.Info::id).containsExactly("first", "second");
        assertThat(registry.describe("first")).isEqualTo(first.role().info());
        assertThat(registry.require(role("first")).execute("hello", TestExecutions.client())).isEqualTo("hello");
        assertThatThrownBy(() -> registry.require(ClientAgent.ROLE)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> registry.require(new AgentRole<>(ClientAgent.class, first.role().info())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsDuplicateIdsAndIncompatibleImplementationsAtStartup() {
        var one = new EchoAgent(role("same"));
        assertThatThrownBy(() -> new AgentRegistry(List.of(one, new EchoAgent(role("same")))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("same");
        assertThatThrownBy(() -> new AgentRegistry(List.of(new EchoAgent(ClientAgent.ROLE))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("client");
    }

    @Test
    void metadataCannotBeChangedThroughTheSuppliedListOrTheResponse() {
        var values = new ArrayList<>(List.of("ECHO"));
        var info = new AgentRole.Info("echo", "复述", "复述原文", values);
        values.clear();
        assertThat(info.capabilities()).containsExactly("ECHO");
        assertThatThrownBy(() -> info.capabilities().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> role("../invalid")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentRole.Info("echo", "复述", "复述原文", List.of(" ")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static AgentRole<EchoAgent> role(String id) {
        return new AgentRole<>(EchoAgent.class, new AgentRole.Info(id, "复述", "复述原文", List.of("ECHO")));
    }

    private record EchoAgent(AgentRole<?> role) implements Agent<String, String> {
        @Override
        public String execute(String input, AgentActivity activity) {
            return input;
        }
    }
}

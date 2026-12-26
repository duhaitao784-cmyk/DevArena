package com.devarena.integration.model;

import java.util.List;

public record ApplicationManifest(int protocolVersion, String scenarioId, int scenarioRevision,
                                  String applicationVersion, Status status, List<String> capabilities) {

    public enum Status { UP, DOWN }

    public ApplicationManifest {
        capabilities = List.copyOf(capabilities);
    }
}

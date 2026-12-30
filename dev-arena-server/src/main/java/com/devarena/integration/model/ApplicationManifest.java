package com.devarena.integration.model;

import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

public record ApplicationManifest(@JsonProperty(required = true) int protocolVersion, String scenarioId,
                                  @JsonProperty(required = true) int scenarioRevision, String applicationVersion,
                                  Status status, List<String> capabilities,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) BookingWindowResult bookingWindow) {

    public enum Status { UP, DOWN }

    public ApplicationManifest {
        Objects.requireNonNull(scenarioId);
        Objects.requireNonNull(applicationVersion);
        Objects.requireNonNull(status);
        capabilities = List.copyOf(capabilities);
        if (bookingWindow != null && !"study-room".equals(scenarioId)) {
            throw new IllegalArgumentException("预约窗口自测仅适用于自习室");
        }
    }

    public ApplicationManifest(int protocolVersion, String scenarioId, int scenarioRevision,
                               String applicationVersion, Status status, List<String> capabilities) {
        this(protocolVersion, scenarioId, scenarioRevision, applicationVersion, status, capabilities, null);
    }
}

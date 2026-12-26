package com.devarena.integration.model;

import java.time.LocalDateTime;

/** version 在绑定、检查和解绑时递增，version=0 只表示从未绑定过。 */
public record IntegrationRecord(long projectId, int version, Integer port, Status status, CheckFailure errorCode,
                                String manifest, LocalDateTime checkedAt, Integer durationMs) {

    public enum Status { UNBOUND, UNCHECKED, CONNECTED, FAILED }

    public static IntegrationRecord unbound(long projectId, int version) {
        return new IntegrationRecord(projectId, version, null, Status.UNBOUND, null, null, null, null);
    }
}

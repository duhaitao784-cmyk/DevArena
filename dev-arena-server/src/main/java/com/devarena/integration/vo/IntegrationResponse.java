package com.devarena.integration.vo;

import java.time.Instant;

import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.CheckFailure;
import com.devarena.integration.model.IntegrationRecord.Status;

public record IntegrationResponse(long projectId, int version, String baseUrl, Status status,
                                  CheckFailure errorCode, String message, Instant checkedAt,
                                  Integer durationMs, ApplicationManifest manifest) {
}

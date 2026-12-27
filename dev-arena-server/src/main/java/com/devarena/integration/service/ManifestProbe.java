package com.devarena.integration.service;

import java.util.HashSet;

import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.CheckFailure;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.scenario.model.Scenario;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

/** 连接检查和业务动作前的复核使用完全相同的清单校验。 */
@Component
@Profile("mysql")
public class ManifestProbe {

    public record Result(ApplicationManifest manifest, CheckFailure errorCode) {
        static Result failed(CheckFailure code) {
            return new Result(null, code);
        }
    }

    private final LearnerHttpClient client;

    public ManifestProbe(LearnerHttpClient client) {
        this.client = client;
    }

    public Result check(int port, IntegrationContract contract) {
        var reply = client.manifest(port);
        if (reply.failure() != null) {
            return Result.failed(switch (reply.failure()) {
                case TIMEOUT -> CheckFailure.CHECK_TIMEOUT;
                case UNREACHABLE, INTERRUPTED -> CheckFailure.CONNECTION_FAILED;
                case REDIRECT -> CheckFailure.REDIRECT_REJECTED;
                case HTTP_ERROR -> CheckFailure.HTTP_ERROR;
                case CONTENT_TYPE -> CheckFailure.INVALID_CONTENT_TYPE;
                case TOO_LARGE -> CheckFailure.MANIFEST_TOO_LARGE;
            });
        }
        return verify(reply.body(), contract);
    }

    static Result verify(byte[] body, IntegrationContract contract) {
        ApplicationManifest manifest;
        try {
            manifest = LearnerHttpClient.JSON.readValue(body, ApplicationManifest.class);
        } catch (JacksonException ex) {
            return Result.failed(CheckFailure.INVALID_MANIFEST);
        }
        if (manifest == null || manifest.scenarioId().length() > 255 || !manifest.scenarioId().matches(Scenario.ID_PATTERN)
                || manifest.scenarioRevision() < 1
                || !manifest.applicationVersion().matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")) {
            return Result.failed(CheckFailure.INVALID_MANIFEST);
        }
        if (manifest.protocolVersion() != contract.protocolVersion()) {
            return Result.failed(CheckFailure.PROTOCOL_MISMATCH);
        }
        if (!manifest.scenarioId().equals(contract.scenarioId())) {
            return Result.failed(CheckFailure.SCENARIO_MISMATCH);
        }
        if (manifest.scenarioRevision() != contract.scenarioRevision()) {
            return Result.failed(CheckFailure.REVISION_MISMATCH);
        }
        var actions = manifest.capabilities();
        if (new HashSet<>(actions).size() != actions.size() || !contract.supportedCapabilities().containsAll(actions)) {
            return Result.failed(CheckFailure.INVALID_CAPABILITIES);
        }
        if (manifest.status() != ApplicationManifest.Status.UP) {
            return Result.failed(CheckFailure.APPLICATION_NOT_READY);
        }
        return new Result(manifest, null);
    }
}

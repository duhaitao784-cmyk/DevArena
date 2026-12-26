package com.devarena.integration.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.HashSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.IntegrationProperties;
import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.CheckFailure;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.scenario.model.Scenario;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/** 只读握手。目标、方法和路径均由服务端构造，不能携带调用方的凭据或跟随重定向。 */
@Component
@Profile("mysql")
public class ManifestProbe implements AutoCloseable {

    private static final int MAX_BYTES = 16 * 1024;
    static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .withCoercionConfig(LogicalType.Integer, config -> config
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.String, CoercionAction.Fail))
            .withCoercionConfig(String.class, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    public record Result(ApplicationManifest manifest, CheckFailure errorCode) {

        static Result failed(CheckFailure code) {
            return new Result(null, code);
        }
    }

    private final IntegrationProperties properties;
    private final HttpClient client;

    public ManifestProbe(IntegrationProperties properties) {
        this.properties = properties;
        this.client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(properties.timeoutMs())).build();
    }

    public Result check(int port, IntegrationContract contract) {
        // 重启后允许的端口可能已变更，检查前必须再验证一次。
        if (!properties.allowedPorts().contains(port)) {
            throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_PORT_NOT_ALLOWED",
                    "原端口已不在允许列表，请重新绑定学员应用");
        }
        var target = URI.create(IntegrationProperties.baseUrl(port) + IntegrationContract.MANIFEST_PATH);
        var request = HttpRequest.newBuilder(target).GET().header("Accept", "application/json")
                .timeout(Duration.ofMillis(properties.timeoutMs())).build();
        // ofInputStream 收到响应头就返回。外层截止时间同时覆盖持续分片或一直不结束的响应体。
        var task = new FutureTask<>(() -> fetch(request, contract));
        Thread.ofVirtual().name("integration-manifest").start(task);
        try {
            return task.get(properties.timeoutMs(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            return Result.failed(CheckFailure.CHECK_TIMEOUT);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INTEGRATION_CHECK_INTERRUPTED", "本次检查已中断");
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof HttpTimeoutException) {
                return Result.failed(CheckFailure.CHECK_TIMEOUT);
            }
            if (ex.getCause() instanceof IOException) {
                return Result.failed(CheckFailure.CONNECTION_FAILED);
            }
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTEGRATION_CHECK_FAILED", "暂时无法完成检查");
        } finally {
            task.cancel(true);
        }
    }

    private Result fetch(HttpRequest request, IntegrationContract contract) throws IOException, InterruptedException {
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            if (response.statusCode() >= 300 && response.statusCode() < 400) {
                return Result.failed(CheckFailure.REDIRECT_REJECTED);
            }
            if (response.statusCode() != 200) {
                return Result.failed(CheckFailure.HTTP_ERROR);
            }
            String type = response.headers().firstValue("Content-Type").orElse("").split(";", 2)[0].strip();
            if (!"application/json".equalsIgnoreCase(type)) {
                return Result.failed(CheckFailure.INVALID_CONTENT_TYPE);
            }
            if (response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_BYTES) {
                return Result.failed(CheckFailure.MANIFEST_TOO_LARGE);
            }
            // 分块传输可能没有长度头，实际读取仍需限量。
            byte[] bytes = body.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                return Result.failed(CheckFailure.MANIFEST_TOO_LARGE);
            }
            return verify(bytes, contract);
        }
    }

    static Result verify(byte[] body, IntegrationContract contract) {
        ApplicationManifest manifest;
        try {
            manifest = JSON.readValue(body, ApplicationManifest.class);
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

    @Override
    public void close() {
        client.shutdownNow();
    }
}

package com.devarena.integration.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.IntegrationProperties;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.integration.model.StudyRoomAction;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/** 清单和业务动作共用同一套本机地址、超时、响应大小和严格 JSON 限制。 */
@Component
@Profile("mysql")
public class LearnerHttpClient implements AutoCloseable {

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

    enum Failure { UNREACHABLE, TIMEOUT, REDIRECT, HTTP_ERROR, CONTENT_TYPE, TOO_LARGE, INTERRUPTED }

    record Reply(int status, byte[] body, Failure failure) {
        static Reply failed(Failure failure) {
            return new Reply(0, null, failure);
        }
    }

    private final IntegrationProperties properties;
    private final HttpClient client;

    public LearnerHttpClient(IntegrationProperties properties) {
        this.properties = properties;
        this.client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
                .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(properties.timeoutMs())).build();
    }

    Reply manifest(int port) {
        return exchange(request(port, IntegrationContract.MANIFEST_PATH, null, null).build(), true);
    }

    Reply studyRoom(int port, long projectId, StudyRoomAction action, String reservationId, Map<String, String> fields) {
        return exchange(studyRoomRequest(port, projectId, action, reservationId, fields).build(), false);
    }

    Reply createWithNotification(int port, long projectId, Map<String, String> fields, String token) {
        var request = studyRoomRequest(port, projectId, StudyRoomAction.CREATE_RESERVATION, null, fields)
                .header(NotificationSimulator.TOKEN_HEADER, token).build();
        return exchange(request, false);
    }

    private HttpRequest.Builder studyRoomRequest(int port, long projectId, StudyRoomAction action, String reservationId,
                                                 Map<String, String> fields) {
        String path = action.path(reservationId);
        String data = fields.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return action.method().equals("GET") ? request(port, path + "?" + data, projectId, null)
                : request(port, path, projectId, data);
    }

    private HttpRequest.Builder request(int port, String path, Long projectId, String form) {
        if (!properties.allowedPorts().contains(port)) {
            throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_PORT_NOT_ALLOWED",
                    "原端口已不在允许列表，请重新绑定学员应用");
        }
        var request = HttpRequest.newBuilder(URI.create(IntegrationProperties.baseUrl(port) + path))
                .header("Accept", "application/json").timeout(Duration.ofMillis(properties.timeoutMs()));
        if (projectId != null) {
            request.header("X-DevArena-Project-Id", Long.toString(projectId));
        }
        if (form != null) {
            request.header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(form));
        }
        return request;
    }

    private Reply exchange(HttpRequest request, boolean manifest) {
        var task = new FutureTask<>(() -> fetch(request, manifest, null));
        Thread.ofVirtual().name("learner-application").start(task);
        return await(task, TimeUnit.MILLISECONDS.toNanos(properties.timeoutMs()));
    }

    record TimedReply(Reply reply, Long startedNanos, Long responseNanos, long durationMs) {
    }

    /** 只并发创建预约。所有请求构造完成后才启动，共享同一截止时间，按参与者顺序收集。 */
    List<TimedReply> createTogether(int port, long projectId, List<Map<String, String>> forms) {
        var requests = forms.stream().map(form ->
                studyRoomRequest(port, projectId, StudyRoomAction.CREATE_RESERVATION, null, form).build()).toList();
        long origin = System.nanoTime();
        long budget = TimeUnit.MILLISECONDS.toNanos(properties.timeoutMs());
        var gate = new CyclicBarrier(requests.size());
        var calls = requests.stream().map(request -> new ConcurrentCall(request, origin, gate, budget)).toList();
        try {
            calls.forEach(call -> Thread.ofVirtual().name("learner-reservation").start(call.task));
            return calls.stream().map(call -> call.collect(budget)).toList();
        } finally {
            calls.forEach(call -> call.task.cancel(true));
        }
    }

    private final class ConcurrentCall {
        private final long origin;
        private final FutureTask<Reply> task;
        private volatile Long started;
        private volatile Long response;
        private volatile Long finished;

        ConcurrentCall(HttpRequest request, long origin, CyclicBarrier gate, long budget) {
            this.origin = origin;
            task = new FutureTask<>(() -> {
                try {
                    gate.await();
                    if (offset() >= budget) {
                        return Reply.failed(Failure.TIMEOUT);
                    }
                    return fetch(request, false, this);
                } catch (BrokenBarrierException ex) {
                    return Reply.failed(Failure.INTERRUPTED);
                } finally {
                    finished = offset();
                }
            });
        }

        long offset() {
            return System.nanoTime() - origin;
        }

        TimedReply collect(long budget) {
            Reply reply;
            try {
                reply = await(task, Math.max(0, budget - offset()));
            } catch (ApiException ex) {
                // 不能因为其中一个请求中断就丢掉其他请求已经返回的预约。
                reply = Reply.failed(Failure.INTERRUPTED);
            }
            Long headers = response;
            Long start = started;
            long end = finished == null ? offset() : finished;
            long duration = start == null ? 0 : TimeUnit.NANOSECONDS.toMillis(Math.max(0, end - start));
            return new TimedReply(reply, start, headers, duration);
        }
    }

    // 收到响应头就能取得流，外层截止时间也覆盖分片迟迟不结束的情况。
    private Reply await(FutureTask<Reply> task, long remainingNanos) {
        try {
            return task.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
            return Reply.failed(Failure.TIMEOUT);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "INTEGRATION_CHECK_INTERRUPTED", "学员应用调用已中断");
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof HttpTimeoutException) {
                return Reply.failed(Failure.TIMEOUT);
            }
            if (ex.getCause() instanceof IOException) {
                return Reply.failed(Failure.UNREACHABLE);
            }
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTEGRATION_CHECK_FAILED", "暂时无法调用学员应用");
        } finally {
            task.cancel(true);
        }
    }

    private Reply fetch(HttpRequest request, boolean manifest, ConcurrentCall call) throws IOException, InterruptedException {
        // 起点在同步屏障之后，终点在收到响应头时。排除清单复核、等候其他线程、读取正文和业务校验。
        if (call != null) {
            call.started = call.offset();
            if (Thread.currentThread().isInterrupted()) {
                return Reply.failed(Failure.INTERRUPTED);
            }
        }
        var response = client.send(request, info -> {
            if (call != null) {
                call.response = call.offset();
            }
            return HttpResponse.BodySubscribers.ofInputStream();
        });
        try (var body = response.body()) {
            int status = response.statusCode();
            if (status >= 300 && status < 400) {
                return Reply.failed(Failure.REDIRECT);
            }
            if (manifest && status != 200 || status >= 500) {
                return Reply.failed(Failure.HTTP_ERROR);
            }
            String type = response.headers().firstValue("Content-Type").orElse("").split(";", 2)[0].strip();
            if (!"application/json".equalsIgnoreCase(type)) {
                return Reply.failed(Failure.CONTENT_TYPE);
            }
            if (response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_BYTES) {
                return Reply.failed(Failure.TOO_LARGE);
            }
            // 分块传输可能没有长度头，实际读取仍需限量。
            byte[] bytes = body.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) {
                return Reply.failed(Failure.TOO_LARGE);
            }
            return new Reply(status, bytes, null);
        }
    }

    @Override
    public void close() {
        client.shutdownNow();
    }
}

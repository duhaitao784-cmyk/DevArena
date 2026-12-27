package com.devarena;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

import static com.devarena.integration.service.NotificationSimulator.TOKEN_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 平台接收端使用真实的随机回环端口。正常用例通过仓库里的学员进程异步发送通知。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "devarena.scenarios.path=", "devarena.scenarios.default-id=study-room", "server.address=127.0.0.1"})
class NotificationIT extends StudyRoomRunTestSupport {

    private static final String PATH = "/dev-arena/v1/mock/notifications";
    private final HttpClient http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private final AtomicReference<String> token = new AtomicReference<>();
    private final AtomicInteger tokenCount = new AtomicInteger();
    private String baseline;

    @LocalServerPort
    int port;

    @AfterEach
    void stopClient() {
        http.shutdownNow();
    }

    private void prepare() throws Exception {
        connect(app.url());
        var acceptance = execute();
        assertThat(acceptance.get("status").asString()).isEqualTo("PASSED");
        baseline = acceptance.get("runId").asString();
    }

    private MockHttpServletRequestBuilder drill() {
        return post(incidents + "/booking-03/run").content(json.writeValueAsBytes(Map.of(
                "integrationVersion", 2, "catalogRevision", 1, "acceptanceRunId", baseline)));
    }

    private JsonNode result(String status, String code) throws Exception {
        var report = send(drill(), 200);
        assertThat(report.get("status").asString()).as(report.toString()).isEqualTo(status);
        assertThat(report.get("code").asString()).isEqualTo(code);
        assertThat(report.at("/baseline/acceptanceRunId").asString()).isEqualTo(baseline);
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(report.at("/cleanup/seatCheck").asString()).isEqualTo("AVAILABLE");
        assertThat(send(get(incidents + "/runs/" + report.get("runId").asString()), 200)).isEqualTo(report);
        return report;
    }

    private CompletableFuture<HttpResponse<String>> notify(String key, String body) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + PATH))
                .timeout(Duration.ofSeconds(8)).header(TOKEN_HEADER, key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    }

    private void useSample(SampleLearner learner) {
        app.handle(exchange -> {
            var header = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (header != null) {
                token.set(header);
                tokenCount.incrementAndGet();
            }
            forward(exchange, exchange.getRequestBody().readAllBytes(), learner, header).send(exchange);
        });
    }

    @Test
    void confirmsBeforeRealDeliveryAndRestoresTheSameReportWithoutTheToken() throws Exception {
        try (var learner = SampleLearner.start("2030-06-01T07:31", port)) {
            useSample(learner);
            prepare();
            assertThat(tokenCount.get()).isZero();
            var before = send(get(incidents + "/preflight"), 200);
            assertThat(before.at("/incidents/2/executionEnabled").asBoolean()).isTrue();
            var seatsBefore = seats();
            var report = result("PASSED", "NOTIFICATION_DELAY_VERIFIED");
            assertThat(tokenCount.get()).isOne();
            assertThat(report.toString()).doesNotContain(token.get(), TOKEN_HEADER, "http://", "DELAY_NOTIFICATION");
            assertThat(report.get("triggered").asBoolean()).isTrue();
            assertThat(report.get("plannedAttempts").asInt()).isOne();
            assertThat(report.get("attempts").size()).isOne();
            assertThat(report.at("/attempts/0/httpStatus").asInt()).isEqualTo(201);
            var notice = report.get("notification");
            long checked = notice.get("checkedNanos").asLong();
            long arrived = notice.get("receivedNanos").asLong();
            long delivered = notice.get("deliveredNanos").asLong();
            assertThat(checked).isGreaterThanOrEqualTo(arrived)
                    .isGreaterThanOrEqualTo(notice.get("confirmedNanos").asLong()).isLessThan(delivered);
            assertThat(notice.get("delayMs").asInt()).isEqualTo(3000);
            assertThat(notice.get("actualDelayMs").asLong()).isGreaterThanOrEqualTo(3000)
                    .isEqualTo(TimeUnit.NANOSECONDS.toMillis(delivered - arrived));
            assertThat(notice.get("reservationDuringDelay")).isEqualTo(report.at("/attempts/0/reservation"))
                    .isEqualTo(report.get("queriedReservation"));
            assertThat(notice.get("reservationId")).isEqualTo(report.at("/queriedReservation/reservationId"));
            assertThat(seats()).isEqualTo(seatsBefore);
            assertThat(send(get(incidents + "/preflight"), 200)).isEqualTo(before);
            assertThat(send(get(history), 200).size()).isOne();
            var list = send(get(incidents + "/runs").param("incidentId", "booking-03"), 200);
            assertThat(list.size()).isOne();
            assertThat(list.toString()).doesNotContain(token.get());
            assertThat(notify(token.get(), report.get("queriedReservation").toString()).join().statusCode()).isEqualTo(404);
            String id = report.get("runId").asString();
            jdbc.update("UPDATE incident_run SET report=JSON_SET(report,'$.notification.actualDelayMs',0) WHERE run_id=?", id);
            assertThat(send(get(incidents + "/runs/" + id), 500).get("code").asString())
                    .isEqualTo("INCIDENT_REPORT_INVALID");
        }
    }

    @Test
    void optionalCapabilityDoesNotBlockNormalAcceptanceOrOtherDrills() throws Exception {
        try (var learner = SampleLearner.start("2030-06-01T07:31", 0)) {
            useSample(learner);
            prepare();
            int calls = app.calls();
            var preflight = send(get(incidents + "/preflight"), 200);
            assertThat(preflight.get("ready").asInt()).isEqualTo(2);
            assertThat(preflight.at("/incidents/2/status").asString()).isEqualTo("UNSUPPORTED");
            assertThat(preflight.at("/incidents/2/missingCapabilities/0").asString()).isEqualTo("RESERVATION_NOTIFICATION");
            var review = send(get(incidents + "/review"), 200);
            assertThat(review.at("/incidents/2/code").asString()).isEqualTo("DEPENDENCY_UNAVAILABLE");
            assertThat(review.at("/recommendations/0/advice").asString()).contains("RESERVATION_NOTIFICATION");
            error(drill(), "DEPENDENCY_UNAVAILABLE");
            assertThat(app.calls()).isEqualTo(calls);
            assertThat(send(get(incidents + "/runs"), 200).size()).isZero();
        }
    }

    @Test
    void missingCallIsInconclusiveAndDoesNotLeaveTheSeatOccupied() throws Exception {
        prepare();
        var before = seats();
        // 代理默认去掉通知标识，模拟已声明能力但没有发送通知的学员应用。
        var report = result("BLOCKED", "NOTIFICATION_NOT_OBSERVED");
        assertThat(report.get("triggered").asBoolean()).isFalse();
        assertThat(report.at("/notification/receiptId").isNull()).isTrue();
        assertThat(report.at("/notification/deliveredNanos").isNull()).isTrue();
        assertThat(seats()).isEqualTo(before);
    }

    @Test
    void waitingForDeliveryBeforeRespondingIsObservableAndFailsTheDrill() throws Exception {
        prepare();
        var receipt = new AtomicReference<HttpResponse<String>>();
        app.handle(exchange -> {
            var reply = forward(exchange);
            String header = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (header != null) {
                receipt.set(notify(header, reply.body()).join());
            }
            reply.send(exchange);
        });
        var report = result("FAILED", "CONFIRMATION_AFTER_NOTIFICATION");
        var review = send(get(incidents + "/review"), 200);
        assertThat(review.at("/incidents/2/evidence").toString()).contains("实测", "送达前未取得");
        assertThat(review.at("/recommendations/0/runId")).isEqualTo(report.get("runId"));
        assertThat(review.at("/recommendations/0/advice").asString()).contains("等待通知送达");
        assertThat(receipt.get().statusCode()).isEqualTo(200);
        assertThat(receipt.get().headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(json.readTree(receipt.get().body()).get("receiptId")).isEqualTo(report.at("/notification/receiptId"));
        assertThat(report.at("/notification/confirmedNanos").asLong())
                .isGreaterThanOrEqualTo(report.at("/notification/deliveredNanos").asLong());
        assertThat(report.get("triggered").asBoolean()).isTrue();
    }

    @Test
    void wrongReservationInTheNoticeIsNeverUsedAsTheCleanupTarget() throws Exception {
        prepare();
        var before = seats();
        app.handle(exchange -> {
            var reply = forward(exchange);
            String header = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (header != null) {
                var id = json.readTree(reply.body()).get("reservationId").asString();
                notify(header, reply.body().replace(id, "unrelated"));
            }
            reply.send(exchange);
        });
        var report = result("FAILED", "NOTIFICATION_MISMATCH");
        assertThat(send(get(incidents + "/review"), 200).at("/incidents/2/evidence").toString())
                .contains("预约号与创建回执不一致");
        assertThat(report.at("/notification/reservationId").asString()).isEqualTo("unrelated");
        assertThat(report.at("/attempts/0/reservation/reservationId").asString()).isNotEqualTo("unrelated");
        assertThat(seats()).isEqualTo(before);
    }

    @Test
    void inconsistentReservationDuringTheDelayIsDetectedEvenIfTheFinalStateWouldMatch() throws Exception {
        prepare();
        var pending = new AtomicBoolean();
        app.handle(exchange -> {
            var reply = forward(exchange);
            String header = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (header != null) {
                notify(header, reply.body());
                pending.set(true);
            } else if (exchange.getRequestMethod().equals("GET") && exchange.getRequestURI().getPath().contains("/reservations/")
                    && pending.compareAndSet(true, false)) {
                reply = new Reply(reply.status(), reply.body().replace("CONFIRMED", "CANCELLED"));
            }
            reply.send(exchange);
        });
        var report = result("FAILED", "PENDING_RESERVATION_MISMATCH");
        assertThat(report.at("/notification/reservationDuringDelay/status").asString()).isEqualTo("CANCELLED");
    }

    @Test
    void aQueryCompletingAfterDeliveryCannotProveTheEarlierReservationState() throws Exception {
        prepare();
        var delivery = new AtomicReference<CompletableFuture<HttpResponse<String>>>();
        app.handle(exchange -> {
            var reply = forward(exchange);
            String header = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (header != null) {
                delivery.set(notify(header, reply.body()));
            } else if (exchange.getRequestMethod().equals("GET") && exchange.getRequestURI().getPath().contains("/reservations/")) {
                delivery.get().join();
            }
            reply.send(exchange);
        });
        var report = result("BLOCKED", "NOTIFICATION_WINDOW_MISSED");
        assertThat(report.get("triggered").asBoolean()).isTrue();
        assertThat(report.at("/notification/checkedNanos").asLong())
                .isGreaterThanOrEqualTo(report.at("/notification/deliveredNanos").asLong());
        assertThat(report.at("/notification/reservationDuringDelay").isNull()).isTrue();
    }

    @Test
    void deliveryAloneDoesNotAuthorizeCancellationWhenTheCreationReceiptIsInvalid() throws Exception {
        prepare();
        var original = new AtomicReference<JsonNode>();
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            var reply = forward(exchange);
            String header = exchange.getRequestHeaders().getFirst(TOKEN_HEADER);
            if (header != null) {
                original.set(json.readTree(reply.body()));
                notify(header, reply.body()).join();
                reply = new Reply(201, "{}");
            }
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            reply.send(exchange);
        });
        var report = send(drill(), 200);
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(report.get("triggered").asBoolean()).isTrue();
        assertThat(report.at("/notification/reservationId")).isEqualTo(original.get().get("reservationId"));
        assertThat(report.at("/notification/confirmedNanos").isNull()).isTrue();
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(report.at("/cleanup/pending/0/requestId")).isEqualTo(report.get("requestId"));
        assertThat(report.at("/cleanup/pending/0/reservationId").isNull()).isTrue();
        assertThat(send(get(incidents + "/runs/" + report.get("runId").asString()), 200)).isEqualTo(report);
        assertThat(cancellations.get()).isZero();
        // 只有测试代理拿到了原始的 201，在断言后使用该回执清理。
        send(post(integration + "/study-room/reservations/" + original.get().get("reservationId").asString() + "/cancel")
                .param("version", "2").content(json.writeValueAsBytes(Map.of(
                        "customerId", original.get().get("customerId").asString()))), 200);
    }

    @Test
    void rejectsRemoteRequestsUnboundTokensAndUnexpectedParameters() throws Exception {
        String unknown = UUID.randomUUID().toString();
        send(post(PATH).with(request -> {
            request.setRemoteAddr("192.0.2.11");
            return request;
        }).header(TOKEN_HEADER, unknown).content("{}"), 403);
        send(post(PATH).content("{}"), 400);
        send(post(PATH).header(TOKEN_HEADER, unknown, unknown).content("{}"), 400);
        send(post(PATH + "?delayMs=1").header(TOKEN_HEADER, unknown).content("{}"), 400);
        send(post(PATH).header(TOKEN_HEADER, unknown).content("a".repeat(4097)), 400);
        var response = notify(unknown, "{}").join();
        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).doesNotContain(unknown);
    }
}

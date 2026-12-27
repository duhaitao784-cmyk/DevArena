package com.devarena;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import com.sun.net.httpserver.HttpExchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class SeatRaceIT extends StudyRoomRunTestSupport {

    private String baseline;
    private final CountDownLatch arrivals = new CountDownLatch(2);

    @BeforeEach
    void prepare() throws Exception {
        connect(app.url());
        var acceptance = execute();
        assertThat(acceptance.get("status").asString()).isEqualTo("PASSED");
        baseline = acceptance.get("runId").asString();
    }

    private MockHttpServletRequestBuilder race() {
        return post(incidents + "/booking-02/run").content(json.writeValueAsBytes(Map.of(
                "integrationVersion", 2, "catalogRevision", 1, "acceptanceRunId", baseline)));
    }

    private JsonNode result(String status, String code) throws Exception {
        var report = send(race(), 200);
        assertThat(report.get("status").asString()).as(report.toString()).isEqualTo(status);
        assertThat(report.get("code").asString()).isEqualTo(code);
        assertThat(report.at("/baseline/acceptanceRunId").asString()).isEqualTo(baseline);
        assertThat(send(get(incidents + "/runs/" + report.get("runId").asString()), 200)).isEqualTo(report);
        return report;
    }

    private static boolean creation(HttpExchange exchange) {
        return exchange.getRequestMethod().equals("POST") && exchange.getRequestURI().getPath().endsWith("/reservations");
    }

    private static void await(CountDownLatch latch) throws IOException {
        try {
            if (!latch.await(3, TimeUnit.SECONDS)) {
                throw new IOException("未收到并发请求");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }
    }

    /** 第一条请求必须等第二条抵达。若平台只做了顺序提交，代理不会发回正常回执。 */
    private void meet(HttpExchange exchange) throws IOException {
        if (creation(exchange)) {
            arrivals.countDown();
            await(arrivals);
        }
    }

    private static Map<String, String> form(byte[] body) {
        return Arrays.stream(new String(body, StandardCharsets.UTF_8).split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(parts -> parts[0], parts -> URLDecoder.decode(parts[1], StandardCharsets.UTF_8)));
    }

    @Test
    void bothRequestsArriveTogetherAndTheSecondParticipantCanWin() throws Exception {
        var preflight = send(get(incidents + "/preflight"), 200);
        assertThat(preflight.at("/incidents/1/executionEnabled").asBoolean()).isTrue();
        var before = seats();
        var secondFinished = new CountDownLatch(1);
        var submissions = new ConcurrentHashMap<String, Map<String, String>>();
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (creation(exchange)) {
                var body = exchange.getRequestBody().readAllBytes();
                var fields = form(body);
                String customer = fields.get("customerId");
                submissions.put(customer, fields);
                if (customer.endsWith("-1")) {
                    await(secondFinished);
                }
                var reply = forward(exchange, body);
                secondFinished.countDown();
                reply.send(exchange);
                return;
            }
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            forward(exchange).send(exchange);
        });
        var report = result("PASSED", "RACE_VERIFIED");
        assertThat(report.get("triggered").asBoolean()).isTrue();
        assertThat(report.at("/race/participants").asInt()).isEqualTo(2);
        assertThat(report.at("/race/winnerNumber").asInt()).isEqualTo(2);
        assertThat(report.at("/attempts/0/httpStatus").asInt()).isEqualTo(409);
        assertThat(report.at("/attempts/0/code").asString()).isEqualTo("SEAT_CONFLICT");
        assertThat(report.at("/attempts/1/httpStatus").asInt()).isEqualTo(201);
        assertThat(report.at("/attempts/1/reservation")).isEqualTo(report.get("queriedReservation"));
        assertThat(report.at("/queriedReservation/customerId")).isEqualTo(report.get("customerId"));
        assertThat(report.get("seatOccupied").asBoolean()).isTrue();
        assertThat(submissions).hasSize(2);
        assertThat(submissions.values()).extracting(m -> m.get("requestId")).doesNotHaveDuplicates();
        long start = 0, end = Long.MAX_VALUE;
        for (var attempt : report.get("attempts")) {
            var p = attempt.get("participant");
            var fields = submissions.get(p.get("customerId").asString());
            assertThat(fields).containsEntry("seatId", report.get("seatId").asString())
                    .containsEntry("requestId", p.get("requestId").asString())
                    .containsEntry("date", report.at("/slot/date").asString())
                    .containsEntry("startTime", report.at("/slot/startTime").asString())
                    .containsEntry("endTime", report.at("/slot/endTime").asString());
            start = Math.max(start, p.get("startedNanos").asLong());
            end = Math.min(end, p.get("responseNanos").asLong());
        }
        assertThat(report.at("/race/overlapNanos").asLong()).isPositive().isEqualTo(end - start);
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(cancellations).hasValue(1);
        assertThat(seats()).isEqualTo(before);
        assertThat(send(get(incidents + "/preflight"), 200)).isEqualTo(preflight);
        assertThat(send(get(history), 200).size()).isOne();
        assertThat(send(get(incidents + "/runs").param("incidentId", "booking-02"), 200).at("/0/runId"))
                .isEqualTo(report.get("runId"));
        assertThat(send(get(incidents + "/runs").param("incidentId", "booking-01"), 200).size()).isZero();
    }

    @Test
    void detectsOversellingAndCleansBothConfirmedBookings() throws Exception {
        var before = seats();
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            // 用示例应用真实保存两条记录，代理让两位顾客都收到同一个座位的成功回执。
            byte[] body = exchange.getRequestBody().readAllBytes();
            if (creation(exchange) && form(body).get("customerId").endsWith("-2")) {
                body = new String(body, StandardCharsets.UTF_8).replace("seatId=S001", "seatId=S002")
                        .getBytes(StandardCharsets.UTF_8);
            }
            var reply = forward(exchange, body);
            String data = reply.body().replace("\"seatId\":\"S002\"", "\"seatId\":\"S001\"");
            new Reply(reply.status(), data).send(exchange);
        });
        var report = result("FAILED", "MULTIPLE_CREATIONS");
        var review = send(get(incidents + "/review"), 200);
        assertThat(review.at("/incidents/1/evidence").toString()).contains("创建成功 2 人", "未确认唯一获胜者");
        assertThat(review.at("/recommendations/0/runId")).isEqualTo(report.get("runId"));
        assertThat(review.at("/recommendations/0/advice").asString()).contains("同一座位时段");
        assertThat(report.get("triggered").asBoolean()).isTrue();
        assertThat(report.at("/race/winnerNumber").isNull()).isTrue();
        assertThat(report.get("attempts").valueStream().map(a -> a.get("httpStatus").asInt()).toList())
                .containsExactly(201, 201);
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isEqualTo(2);
        assertThat(cancellations).hasValue(2);
        assertThat(seats()).isEqualTo(before);
    }

    @Test
    void aDifferentConflictIsNotAnExpectedSeatConflict() throws Exception {
        app.handle(exchange -> {
            meet(exchange);
            var reply = forward(exchange);
            new Reply(reply.status(), reply.body().replace("SEAT_CONFLICT", "REQUEST_ID_CONFLICT")).send(exchange);
        });
        var report = result("FAILED", "EXPECTED_SEAT_CONFLICT");
        assertThat(report.get("attempts").valueStream().map(a -> a.get("code").asString()).toList())
                .containsExactlyInAnyOrder("CREATED", "REQUEST_ID_CONFLICT");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isOne();
    }

    @Test
    void aReplayCannotEstablishOwnershipForANewParticipant() throws Exception {
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            var reply = forward(exchange);
            new Reply(reply.status() == 201 ? 200 : reply.status(), reply.body()).send(exchange);
        });
        var report = result("FAILED", "UNEXPECTED_REPLAY");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(report.at("/cleanup/pending/0/reservationId").asString()).isNotBlank();
        assertThat(cancellations).hasValue(0);
    }

    @Test
    void oneTimedOutRequestDoesNotHideOrRepeatTheOtherSuccessfulWrite() throws Exception {
        var releaseResponse = new CountDownLatch(1);
        var secondWon = new CountDownLatch(1);
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (creation(exchange)) {
                writes.incrementAndGet();
                byte[] body = exchange.getRequestBody().readAllBytes();
                if (form(body).get("customerId").endsWith("-1")) {
                    await(secondWon);
                    forward(exchange, body);
                    try {
                        releaseResponse.await(12, TimeUnit.SECONDS);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
                var reply = forward(exchange, body);
                secondWon.countDown();
                reply.send(exchange);
                return;
            }
            forward(exchange).send(exchange);
        });
        try {
            var report = result("BLOCKED", "APPLICATION_TIMEOUT");
            assertThat(report.get("triggered").asBoolean()).isFalse();
            assertThat(report.at("/race/overlapNanos").isNull()).isTrue();
            assertThat(report.at("/attempts/0/httpStatus").isNull()).isTrue();
            assertThat(report.at("/attempts/1/httpStatus").asInt()).isEqualTo(201);
            assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isOne();
            assertThat(report.at("/cleanup/pending/0/requestId")).isEqualTo(report.at("/attempts/0/participant/requestId"));
            assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
            assertThat(writes).hasValue(2);
        } finally {
            releaseResponse.countDown();
        }
    }

    @Test
    void aForgedCreationReplyIsNotTrustedForScoringOrCleanup() throws Exception {
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            var reply = forward(exchange);
            new Reply(reply.status(), reply.body().replaceFirst("guest-", "foreign-")).send(exchange);
        });
        var report = result("BLOCKED", "INVALID_APPLICATION_RESPONSE");
        assertThat(report.get("triggered").asBoolean()).isFalse();
        assertThat(report.toString()).doesNotContain("foreign-");
        assertThat(report.at("/cleanup/pending").size()).isOne();
        assertThat(cancellations).hasValue(0);
    }

    @Test
    void anUnconfirmedCancellationBlocksSuccessEvenIfThereWasOneWinner() throws Exception {
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
                new Reply(500, "private-details").send(exchange);
                return;
            }
            forward(exchange).send(exchange);
        });
        var report = result("BLOCKED", "CLEANUP_REQUIRED");
        assertThat(report.get("triggered").asBoolean()).isTrue();
        assertThat(report.at("/cleanup/pending/0/reservationId")).isEqualTo(report.at("/queriedReservation/reservationId"));
        assertThat(cancellations).hasValue(1);
    }

    @Test
    void noAvailableSeatBlocksBeforeTheFirstSubmission() throws Exception {
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            var reply = forward(exchange);
            new Reply(reply.status(), reply.body().replaceFirst("\\[\"S001\"[^]]*]", "[]")).send(exchange);
        });
        var report = result("BLOCKED", "NO_AVAILABLE_SEAT");
        assertThat(send(get(incidents + "/review"), 200).at("/incidents/1/evidence").toString())
                .contains("没有记录到预约提交回执").doesNotContain("参与者", "创建成功", "共同在途");
        assertThat(report.get("triggered").asBoolean()).isFalse();
        assertThat(report.get("attempts").size()).isZero();
        assertThat(report.at("/race/overlapNanos").isNull()).isTrue();
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        assertThat(writes).hasValue(0);
    }

    @Test
    void allConflictsWhileTheSeatIsStillFreeFailTheDrill() throws Exception {
        app.handle(exchange -> {
            meet(exchange);
            if (creation(exchange)) {
                new Reply(409, "{\"code\":\"SEAT_CONFLICT\"}").send(exchange);
                return;
            }
            forward(exchange).send(exchange);
        });
        var report = result("FAILED", "NO_WINNER");
        assertThat(report.get("seatOccupied").asBoolean()).isFalse();
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
    }

    @Test
    void anOutsideCustomerTakingTheSeatMustNotBeCancelled() throws Exception {
        var inserted = new AtomicBoolean();
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            meet(exchange);
            if (creation(exchange)) {
                if (inserted.compareAndSet(false, true)) {
                    var data = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
                            .replaceFirst("customerId=[^&]+", "customerId=visitor")
                            .replaceFirst("requestId=[^&]+", "requestId=outside");
                    forward(exchange, data.getBytes(StandardCharsets.UTF_8));
                }
                new Reply(409, "{\"code\":\"SEAT_CONFLICT\"}").send(exchange);
                return;
            }
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            forward(exchange).send(exchange);
        });
        var report = result("BLOCKED", "SEAT_TAKEN");
        assertThat(report.get("seatOccupied").asBoolean()).isTrue();
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        assertThat(cancellations).hasValue(0);
    }

    @Test
    void racingExcludesOtherRunsAndAnUnbindStopsFollowUpRequests() throws Exception {
        var release = new CountDownLatch(1);
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            var reply = forward(exchange);
            if (creation(exchange)) {
                meet(exchange);
                await(release);
            }
            reply.send(exchange);
        });
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = tasks.submit(() -> send(race(), 200));
            try {
                assertThat(arrivals.await(5, TimeUnit.SECONDS)).isTrue();
                error(race(), "INCIDENT_IN_PROGRESS");
                error(request(), "INCIDENT_IN_PROGRESS");
                send(delete(integration).param("version", "2"), 200);
            } finally {
                release.countDown();
            }
            var report = pending.get(6, TimeUnit.SECONDS);
            assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
            assertThat(report.get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
            assertThat(report.get("triggered").asBoolean()).isFalse();
            assertThat(report.at("/cleanup/pending").size()).isEqualTo(2);
            assertThat(cancellations).hasValue(0);
            assertThat(send(get(incidents + "/runs/" + report.get("runId").asString()), 200)).isEqualTo(report);
        }
    }

    @Test
    void readsRejectTamperedTimeWindowsParticipantIdentitiesAndWinners() throws Exception {
        app.handle(exchange -> {
            meet(exchange);
            forward(exchange).send(exchange);
        });
        var report = result("PASSED", "RACE_VERIFIED");
        String id = report.get("runId").asString();
        var saved = jdbc.queryForObject("SELECT report FROM incident_run WHERE run_id = ?", String.class, id);
        for (String edit : List.of(
                "JSON_SET(report, '$.race.overlapNanos', 0)",
                "JSON_SET(report, '$.race.winnerNumber', 7)",
                "JSON_SET(report, '$.attempts[0].participant.responseNanos', 9223372036854775807)",
                "JSON_REMOVE(report, '$.attempts[0].participant.responseNanos')",
                "JSON_SET(report, '$.attempts[1].participant.customerId', report->>'$.attempts[0].participant.customerId')",
                "JSON_SET(report, '$.attempts[0].httpStatus', 200)",
                "JSON_REMOVE(report, '$.race')")) {
            jdbc.update("UPDATE incident_run SET report = " + edit + " WHERE run_id = ?", id);
            var response = send(get(incidents + "/runs/" + id), 500);
            assertThat(response.get("code").asString()).isEqualTo("INCIDENT_REPORT_INVALID");
            jdbc.update("UPDATE incident_run SET report = ? WHERE run_id = ?", saved, id);
        }
        assertThat(send(get(incidents + "/runs/" + id), 200)).isEqualTo(report);
    }
}

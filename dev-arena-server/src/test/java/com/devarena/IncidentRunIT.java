package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class IncidentRunIT extends StudyRoomRunTestSupport {

    private String prepare() throws Exception {
        connect(app.url());
        var baseline = execute();
        assertThat(baseline.get("status").asString()).isEqualTo("PASSED");
        return baseline.get("runId").asString();
    }

    private MockHttpServletRequestBuilder drill(String id, int version, int revision, String baseline) {
        return post(incidents + "/" + id + "/run").content(json.writeValueAsBytes(Map.of(
                "integrationVersion", version, "catalogRevision", revision, "acceptanceRunId", baseline)));
    }

    private MockHttpServletRequestBuilder drill(String baseline) {
        return drill("booking-01", 2, 1, baseline);
    }

    private JsonNode runDrill(String baseline, String status, String code) throws Exception {
        var result = send(drill(baseline), 200);
        assertThat(result.get("status").asString()).isEqualTo(status);
        assertThat(result.get("code").asString()).isEqualTo(code);
        assertThat(result.at("/baseline/acceptanceRunId").asString()).isEqualTo(baseline);
        assertThat(send(get(incidents + "/runs/" + result.get("runId").asString()), 200)).isEqualTo(result);
        return result;
    }

    @Test
    void repeatsExactlyOneRequestVerifiesTheBookingAndPreservesTheNormalBaseline() throws Exception {
        String baseline = prepare();
        var original = send(get(history + "/" + baseline), 200);
        var before = seats();
        var preflight = send(get(incidents + "/preflight"), 200);
        var bodies = new CopyOnWriteArrayList<String>();
        var actions = new CopyOnWriteArrayList<String>();
        app.handle(exchange -> {
            var path = exchange.getRequestURI().getPath();
            byte[] body = exchange.getRequestBody().readAllBytes();
            if (!path.endsWith("/manifest")) {
                actions.add(path.substring(path.lastIndexOf('/') + 1));
            }
            if (path.endsWith("/reservations")) {
                bodies.add(new String(body, StandardCharsets.UTF_8));
            }
            forward(exchange, body).send(exchange);
        });
        var result = runDrill(baseline, "PASSED", "RETRY_VERIFIED");
        assertThat(result.get("incidentId").asString()).isEqualTo("booking-01");
        assertThat(result.get("triggered").asBoolean()).isTrue();
        assertThat(result.get("plannedAttempts").asInt()).isEqualTo(2);
        assertThat(result.get("attempts").size()).isEqualTo(2);
        assertThat(result.at("/attempts/0/httpStatus").asInt()).isEqualTo(201);
        assertThat(result.at("/attempts/1/httpStatus").asInt()).isEqualTo(200);
        var booking = result.get("queriedReservation");
        assertThat(booking).isEqualTo(result.at("/attempts/0/reservation")).isEqualTo(result.at("/attempts/1/reservation"));
        assertThat(booking.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(booking.get("requestId")).isEqualTo(result.get("requestId"));
        assertThat(result.get("seatOccupied").asBoolean()).isTrue();
        assertThat(result.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(result.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(result.at("/cleanup/seatCheck").asString()).isEqualTo("AVAILABLE");
        assertThat(bodies).hasSize(2);
        assertThat(bodies.getFirst()).contains(result.get("requestId").asString()).isEqualTo(bodies.getLast());
        String id = booking.get("reservationId").asString();
        assertThat(actions).containsExactly("available", "reservations", "reservations", id, "available",
                id, "cancel", id, "available");
        assertThat(seats()).isEqualTo(before);
        assertThat(send(get(integration + "/study-room/reservations/" + id).param("version", "2")
                .param("customerId", result.get("customerId").asString()), 200).get("status").asString())
                .isEqualTo("CANCELLED");
        var next = runDrill(baseline, "PASSED", "RETRY_VERIFIED");
        assertThat(next.get("requestId")).isNotEqualTo(result.get("requestId"));
        assertThat(next.get("customerId")).isNotEqualTo(result.get("customerId"));
        assertThat(send(get(history), 200).size()).isOne();
        assertThat(send(get(history + "/" + baseline), 200)).isEqualTo(original);
        assertThat(send(get(incidents + "/preflight"), 200)).isEqualTo(preflight);
        assertThat(result.toString()).doesNotContain("http://", "baselineCaseIds", "RETRY_CREATE", "expected");
    }

    @Test
    void rejectsStaleOrInvalidPlansBeforeCallingTheLearnerOrSavingAnything() throws Exception {
        var menu = send(get("/api/v1/scenarios/study-room/incidents"), 200);
        assertThat(menu.get("executionEnabled").asBoolean()).isTrue();
        assertThat(menu.at("/incidents/0/executionEnabled").asBoolean()).isTrue();
        assertThat(menu.at("/incidents/1/executionEnabled").asBoolean()).isTrue();
        assertThat(menu.at("/incidents/2/executionEnabled").asBoolean()).isTrue();
        connect(app.url());
        var unknown = UUID.randomUUID().toString();
        int calls = app.calls();
        error(drill(unknown), "NO_ACCEPTANCE_RUN");
        assertThat(app.calls()).isEqualTo(calls);
        var older = execute().get("runId").asString();
        var latest = execute().get("runId").asString();
        calls = app.calls();
        for (String body : List.of("{}", "{\"integrationVersion\":2,\"catalogRevision\":1}",
                "{\"integrationVersion\":2,\"catalogRevision\":1,\"acceptanceRunId\":\"bad\"}",
                "{\"integrationVersion\":2,\"catalogRevision\":1,\"acceptanceRunId\":\"" + latest
                        + "\",\"baseUrl\":\"http://localhost:8080\",\"attempts\":3}")) {
            send(post(incidents + "/booking-01/run").content(body), 400);
        }
        send(drill("booking-01", -1, 1, latest), 400);
        send(drill("booking-01", 2, 0, latest), 400);
        send(drill("unknown", 2, 1, latest), 404);
        error(drill("booking-01", 2, 2, latest), "INCIDENT_CATALOG_CHANGED");
        error(drill("booking-01", 1, 1, latest), "INTEGRATION_VERSION_CONFLICT");
        error(drill("booking-02", 2, 1, older), "ACCEPTANCE_BASELINE_CHANGED");
        error(drill("booking-03", 2, 1, older), "ACCEPTANCE_BASELINE_CHANGED");
        error(drill(older), "ACCEPTANCE_BASELINE_CHANGED");
        error(drill(unknown), "ACCEPTANCE_BASELINE_CHANGED");
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        error(drill(latest), "PROJECT_ARCHIVED");
        assertThat(send(get(incidents + "/runs"), 200).size()).isZero();
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void historyIsProjectScopedAndIndependentOfTheLiveApp() throws Exception {
        var baseline = prepare();
        var first = runDrill(baseline, "PASSED", "RETRY_VERIFIED");
        var second = runDrill(baseline, "PASSED", "RETRY_VERIFIED");
        send(delete(integration).param("version", "2"), 200);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        int calls = app.calls();
        String runs = incidents + "/runs";
        var list = send(get(runs).param("incidentId", "booking-01").param("status", "PASSED"), 200);
        assertThat(list.size()).isEqualTo(2);
        assertThat(list.at("/0/runId")).isEqualTo(second.get("runId"));
        assertThat(list.at("/0/acceptanceRunId").asString()).isEqualTo(baseline);
        assertThat(list.at("/0/triggered").asBoolean()).isTrue();
        assertThat(list.at("/0/cleanupStatus").asString()).isEqualTo("VERIFIED");
        assertThat(list.toString()).doesNotContain("customerId", "attempts", "queriedReservation");
        var tail = send(get(runs).param("limit", "1").param("offset", "1"), 200);
        assertThat(tail.size()).isOne();
        assertThat(tail.get(0)).isEqualTo(list.get(1));
        assertThat(send(get(runs).param("incidentId", "booking-02"), 200).size()).isZero();
        assertThat(send(get(runs).param("status", "FAILED"), 200).size()).isZero();
        send(get(runs).param("status", "READY"), 400);
        send(get(runs).param("offset", "-1"), 400);
        send(get(runs).param("limit", "101"), 400);
        send(get(runs + "/bad"), 400);
        var id = first.get("runId").asString();
        assertThat(send(get(runs + "/" + id), 200)).isEqualTo(first);
        long other = projects.create(new CreateProjectRequest("另一家自习室", "study-room")).getId();
        String otherRuns = "/api/v1/projects/" + other + "/incidents/runs";
        assertThat(send(get(otherRuns), 200).size()).isZero();
        assertThat(send(get(otherRuns + "/" + id), 404).get("code").asString()).isEqualTo("INCIDENT_RUN_NOT_FOUND");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void aFullRoomDoesNotTriggerTheScenarioOrLeaveAnyWrites() throws Exception {
        String baseline = prepare();
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            var reply = forward(exchange);
            new Reply(reply.status(), reply.body().replaceFirst("\\[\"S001\"[^]]*]", "[]")).send(exchange);
        });
        var result = runDrill(baseline, "BLOCKED", "NO_AVAILABLE_SEAT");
        assertThat(result.get("attempts").size()).isZero();
        assertThat(result.get("triggered").asBoolean()).isFalse();
        assertThat(result.at("/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        assertThat(writes).hasValue(0);
    }

    @Test
    void distinguishesTheInitialSeatConflictFromAnIncorrectRejectionOfTheRetry() throws Exception {
        String baseline = prepare();
        var rejectFirst = new AtomicBoolean(true);
        var submissions = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/reservations")
                    && (submissions.incrementAndGet() == 2 || rejectFirst.get())) {
                new Reply(409, "{\"code\":\"SEAT_CONFLICT\"}").send(exchange);
                return;
            }
            forward(exchange).send(exchange);
        });
        var first = runDrill(baseline, "BLOCKED", "SEAT_CONFLICT");
        assertThat(first.get("triggered").asBoolean()).isFalse();
        assertThat(first.get("attempts").size()).isOne();
        rejectFirst.set(false);
        submissions.set(0);
        var second = runDrill(baseline, "FAILED", "SEAT_CONFLICT");
        assertThat(second.get("triggered").asBoolean()).isTrue();
        assertThat(second.at("/attempts/1/httpStatus").asInt()).isEqualTo(409);
        assertThat(second.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(send(get(incidents + "/runs").param("status", "FAILED"), 200).size()).isOne();
    }

    @Test
    void aSecondCreatedReceiptFailsAndOnlyDistinctOwnedReservationsAreReleased() throws Exception {
        String baseline = prepare();
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            var reply = forward(exchange);
            if (path.endsWith("/reservations")) {
                new Reply(201, reply.body()).send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var result = runDrill(baseline, "FAILED", "DUPLICATE_CREATION");
        assertThat(result.at("/attempts/1/httpStatus").asInt()).isEqualTo(201);
        assertThat(result.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(cancellations).hasValue(1);
    }

    @Test
    void aSecondReservationIsAlsoCheckedAndCancelledIfItsCreationWasConfirmed() throws Exception {
        String baseline = prepare();
        var extra = new AtomicReference<String>();
        var cancelled = new AtomicBoolean();
        app.handle(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.contains("/reservations/second")) {
                if (path.endsWith("/cancel")) {
                    cancelled.set(true);
                }
                new Reply(200, cancelled.get() ? extra.get().replace("CONFIRMED", "CANCELLED") : extra.get())
                        .send(exchange);
                return;
            }
            var reply = forward(exchange);
            if (path.endsWith("/reservations") && reply.status() == 200) {
                extra.set(reply.body().replaceFirst("\"reservationId\":\"[^\"]+\"", "\"reservationId\":\"second\""));
                new Reply(201, extra.get()).send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var result = runDrill(baseline, "FAILED", "DUPLICATE_CREATION");
        assertThat(result.at("/attempts/1/reservation/reservationId").asString()).isEqualTo("second");
        assertThat(result.at("/cleanup/verifiedCancelled").asInt()).isEqualTo(2);
        var review = send(get(incidents + "/review"), 200);
        assertThat(review.at("/incidents/0/evidence").toString()).contains("2 个预约号");
        assertThat(review.at("/recommendations/0/advice").asString()).contains("多个预约号");
        assertThat(cancelled).isTrue();
    }

    @Test
    void anUnknownReplayIsFlaggedAndNeverCancelled() throws Exception {
        String baseline = prepare();
        var cancellations = new CopyOnWriteArrayList<String>();
        var first = new AtomicBoolean(true);
        app.handle(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.endsWith("/cancel")) {
                cancellations.add(path);
            }
            var reply = forward(exchange);
            if (path.endsWith("/reservations") && (first.get() || reply.status() == 200)) {
                new Reply(200, reply.body().replaceFirst("\"reservationId\":\"[^\"]+\"",
                        "\"reservationId\":\"unknown\"")).send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var blocked = runDrill(baseline, "BLOCKED", "UNEXPECTED_REPLAY");
        assertThat(blocked.get("attempts").size()).isOne();
        assertThat(blocked.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(cancellations).isEmpty();
        first.set(false);
        var mismatch = runDrill(baseline, "FAILED", "REPLAY_MISMATCH");
        assertThat(mismatch.at("/cleanup/pending/0/reservationId").asString()).isEqualTo("unknown");
        assertThat(mismatch.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(cancellations).hasSize(1);
        assertThat(cancellations.getFirst()).contains(mismatch.at("/attempts/0/reservation/reservationId").asString())
                .doesNotContain("unknown");
    }

    @Test
    void lostReceiptsStopFurtherSubmissionsAndUnconfirmedWritesRemainVisible() throws Exception {
        String baseline = prepare();
        var failAt = new AtomicInteger(1);
        var submissions = new AtomicInteger();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations")
                    && submissions.incrementAndGet() == failAt.get()) {
                new Reply(500, "private-details").send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        for (int position : List.of(1, 2)) {
            submissions.set(0);
            failAt.set(position);
            var result = runDrill(baseline, "BLOCKED", "APPLICATION_UNAVAILABLE");
            assertThat(submissions).hasValue(position);
            assertThat(result.get("triggered").asBoolean()).isFalse();
            assertThat(result.get("attempts").get(position - 1).get("httpStatus").isNull()).isTrue();
            assertThat(result.at("/cleanup/pending/0/requestId")).isEqualTo(result.get("requestId"));
            assertThat(result.at("/cleanup/pending/0/reservationId").isNull()).isTrue();
            assertThat(result.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
            assertThat(result.at("/cleanup/verifiedCancelled").asInt()).isEqualTo(position - 1);
        }
    }

    @Test
    void anActualTimeoutAfterWritingNeverReplaysTheUnconfirmedRequest() throws Exception {
        String baseline = prepare();
        var writes = new AtomicInteger();
        var release = new CountDownLatch(1);
        app.handle(exchange -> {
            var reply = forward(exchange);
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                return;
            }
            reply.send(exchange);
        });
        try {
            var result = runDrill(baseline, "BLOCKED", "APPLICATION_TIMEOUT");
            assertThat(writes).hasValue(1);
            assertThat(result.get("triggered").asBoolean()).isFalse();
            assertThat(result.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
            assertThat(result.at("/cleanup/pending/0/requestId")).isEqualTo(result.get("requestId"));
        } finally {
            release.countDown();
        }
    }

    @Test
    void matchingReceiptsAloneAreInsufficientWithoutTheReservationAndSeatEvidence() throws Exception {
        String baseline = prepare();
        var changeQuery = new AtomicBoolean(true);
        app.handle(exchange -> {
            var reply = forward(exchange);
            String path = exchange.getRequestURI().getPath();
            if (path.contains("/reservations/") && changeQuery.getAndSet(false)) {
                new Reply(200, reply.body().replace("CONFIRMED", "CANCELLED")).send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var mismatch = runDrill(baseline, "FAILED", "RESERVATION_MISMATCH");
        assertThat(mismatch.at("/queriedReservation/status").asString()).isEqualTo("CANCELLED");
        assertThat(mismatch.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        var available = new AtomicInteger();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/available") && available.incrementAndGet() == 2) {
                new Reply(200, reply.body().replace("S002", "S001")).send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var unoccupied = runDrill(baseline, "FAILED", "SEAT_STILL_AVAILABLE");
        assertThat(unoccupied.get("seatOccupied").asBoolean()).isFalse();
        assertThat(unoccupied.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
    }

    @Test
    void anUnconfirmedCancellationBlocksSuccessWithoutRetryingTheWrite() throws Exception {
        String baseline = prepare();
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
                new Reply(500, "private-details").send(exchange);
                return;
            }
            forward(exchange).send(exchange);
        });
        var result = runDrill(baseline, "BLOCKED", "CLEANUP_REQUIRED");
        assertThat(result.get("triggered").asBoolean()).isTrue();
        assertThat(result.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(result.at("/cleanup/pending/0/reservationId"))
                .isEqualTo(result.at("/queriedReservation/reservationId"));
        assertThat(cancellations).hasValue(1);
    }

    @Test
    void aRunningDrillExcludesOtherRunsAndCannotFollowAChangedBinding() throws Exception {
        String baseline = prepare();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if ("POST".equals(exchange.getRequestMethod()) && writes.incrementAndGet() == 1) {
                entered.countDown();
                try {
                    release.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            reply.send(exchange);
        });
        try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = tasks.submit(() -> send(drill(baseline), 200));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                error(drill(baseline), "INCIDENT_IN_PROGRESS");
                error(request(), "INCIDENT_IN_PROGRESS");
                send(delete(integration).param("version", "2"), 200);
            } finally {
                release.countDown();
            }
            var report = pending.get(6, TimeUnit.SECONDS);
            assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
            assertThat(report.get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
            assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
            assertThat(report.at("/cleanup/pending/0/requestId")).isEqualTo(report.get("requestId"));
            assertThat(writes).hasValue(1);
        }
        assertThat(send(get(incidents + "/runs"), 200).size()).isOne();
        error(drill(baseline), "INTEGRATION_VERSION_CONFLICT");
    }

    @Test
    void databaseRejectsDetachedSummariesAndIncompletePasses() throws Exception {
        var baseline = prepare();
        var report = runDrill(baseline, "PASSED", "RETRY_VERIFIED");
        var id = report.get("runId").asString();
        for (String update : List.of("triggered = 0", "cleanup_status = 'REVIEW_REQUIRED'", "duration_ms = -1",
                "code = 'NO_AVAILABLE_SEAT'", "status = 'BLOCKED'", "report = JSON_OBJECT()",
                "report = JSON_REMOVE(report, '$.attempts[1]')", "report = JSON_REMOVE(report, '$.baseline')",
                "project_id = 9223372036854775807")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE incident_run SET " + update + " WHERE run_id = ?", id))
                    .as(update).isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.update("DELETE FROM acceptance_run WHERE run_id = ?", baseline))
                .isInstanceOf(DataAccessException.class);
        assertThat(send(get(incidents + "/runs/" + id), 200)).isEqualTo(report);
        jdbc.update("UPDATE incident_run SET report = JSON_REMOVE(report, '$.queriedReservation') WHERE run_id = ?", id);
        var invalid = send(get(incidents + "/runs/" + id), 500);
        assertThat(invalid.get("code").asString()).isEqualTo("INCIDENT_REPORT_INVALID");
    }

    @Test
    void failedStorageReturnsTheFullReportAfterCleanupAndReleasesTheLock() throws Exception {
        var baseline = prepare();
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            forward(exchange).send(exchange);
        });
        jdbc.execute("ALTER TABLE incident_run ADD CONSTRAINT test_refuse_drill CHECK (project_id <> " + project + ")");
        try {
            var failure = send(drill(baseline), 503);
            assertThat(failure.get("code").asString()).isEqualTo("INCIDENT_SAVE_FAILED");
            assertThat(failure.at("/report/runId").asString()).isNotBlank();
            assertThat(failure.at("/report/status").asString()).isEqualTo("PASSED");
            assertThat(failure.at("/report/cleanup/status").asString()).isEqualTo("VERIFIED");
            assertThat(failure.toString()).doesNotContain("test_refuse_drill", "INSERT INTO");
            assertThat(send(get(incidents + "/runs"), 200).size()).isZero();
            assertThat(writes).hasValue(3);
        } finally {
            jdbc.execute("ALTER TABLE incident_run DROP CONSTRAINT test_refuse_drill");
        }
        runDrill(baseline, "PASSED", "RETRY_VERIFIED");
    }
}

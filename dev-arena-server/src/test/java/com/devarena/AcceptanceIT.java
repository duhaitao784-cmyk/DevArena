package com.devarena;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.sun.net.httpserver.HttpExchange;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class AcceptanceIT extends MySqlIntegrationTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2030-05-31T23:31:00Z"), ZoneOffset.UTC);
        }
    }

    private static final HttpClient HTTP = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private static SampleLearner sample;
    private static MockLearnerApp app;

    @DynamicPropertySource
    static void applications(DynamicPropertyRegistry properties) throws Exception {
        sample = SampleLearner.start("2030-06-01T07:31");
        app = new MockLearnerApp();
        properties.add("devarena.integration.allowed-ports", () -> app.port() + "," + sample.manifest().getPort());
        properties.add("devarena.integration.timeout-ms", () -> 5000);
    }

    @AfterAll
    static void stop() throws Exception {
        HTTP.shutdownNow();
        if (app != null) {
            app.close();
        }
        if (sample != null) {
            sample.close();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectService projects;
    @Autowired JdbcTemplate jdbc;

    private long project;
    private String integration;
    private String run;
    private String history;

    @BeforeEach
    void setup() {
        project = projects.create(new CreateProjectRequest("自习室验收", "study-room")).getId();
        integration = "/api/v1/projects/" + project + "/integration";
        run = "/api/v1/projects/" + project + "/acceptance/run";
        history = "/api/v1/projects/" + project + "/acceptance/runs";
        app.handle(exchange -> forward(exchange).send(exchange));
    }

    @Test
    void runsAllCasesAgainstTheRealSampleTwiceWithoutChangingManualBookingsOrProjectData() throws Exception {
        var snapshot = connect("http://127.0.0.1:" + sample.manifest().getPort());
        String reservations = integration + "/study-room/reservations";
        var manual = send(post(reservations).param("version", "2").content("""
                {"requestId":"manual","customerId":"real","seatId":"S001",
                 "date":"2030-06-02","startTime":"09:00","endTime":"10:00"}
                """), 201);
        var before = seats();
        var cases = send(get("/api/v1/scenarios/study-room/acceptance-cases"), 200);
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("PASSED");
        assertThat(report.get("projectId").asLong()).isEqualTo(project);
        assertThat(report.get("suiteVersion")).isEqualTo(cases.get("suiteVersion"));
        assertThat(report.get("applicationVersion")).isEqualTo(snapshot.at("/manifest/applicationVersion"));
        assertThat(report.get("integrationVersion").asInt()).isEqualTo(2);
        assertThat(report.at("/slot/date").asString()).isEqualTo("2030-06-02");
        assertThat(report.get("seatId").asString()).isEqualTo("S002");
        assertThat(report.get("passed").asInt()).isEqualTo(15);
        assertThat(report.get("checks").valueStream().map(item -> item.get("id").asString()).toList())
                .isEqualTo(cases.get("cases").valueStream().map(item -> item.get("id").asString()).toList());
        assertThat(step(report, "REJECT_OVERLAP").get("code").asString()).isEqualTo("SEAT_CONFLICT");
        assertThat(step(report, "LAST_BOOKABLE_DAY").at("/slot/date").asString()).isEqualTo("2030-06-08");
        assertThat(step(report, "OUTSIDE_WINDOW").at("/slot/date").asString()).isEqualTo("2030-06-09");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isEqualTo(2);
        assertThat(report.at("/cleanup/seatCheck").asString()).isEqualTo("AVAILABLE");
        assertThat(report.at("/cleanup/pending").size()).isZero();
        var second = execute();
        assertThat(second.get("status").asString()).isEqualTo("PASSED");
        assertThat(second.get("runId")).isNotEqualTo(report.get("runId"));
        var comparison = compare(report, second, 200);
        assertThat(comparison.get("differences").size()).isZero();
        assertThat(comparison.get("unchanged").asInt()).isEqualTo(15);
        assertThat(comparison.get("cleanupChanged").asBoolean()).isFalse();
        assertThat(seats()).isEqualTo(before);
        assertThat(send(get(reservations + "/" + manual.get("reservationId").asString())
                .param("version", "2").param("customerId", "real"), 200)).isEqualTo(manual);
        assertThat(send(get(integration), 200)).isEqualTo(snapshot);
        for (var table : List.of("conversation", "agent_execution", "requirement")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE project_id = ?", Long.class, project))
                    .isZero();
        }
    }

    @Test
    void rejectsUnknownInputsAndIncompleteOrStaleBindingsBeforeSendingAnyBusinessRequest() throws Exception {
        int before = app.calls();
        for (var body : List.of("{}", "null", "{\"version\":-1}", "{\"version\":\"2\"}", "{\"version\":1.5}",
                "{\"version\":0,\"baseUrl\":\"http://localhost:8081\"}", "{\"version\":0,\"seatId\":\"S001\"}")) {
            assertThat(send(post(run).content(body), 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
        }
        error(post(run).content("{\"version\":0}"), "INTEGRATION_NOT_CONNECTED");
        long tea = projects.create(new CreateProjectRequest("茶饮店", "tea-shop")).getId();
        error(post("/api/v1/projects/" + tea + "/acceptance/run").content("{\"version\":0}"), "STUDY_ROOM_REQUIRED");
        assertThat(app.calls()).isEqualTo(before);
        app.reply(MockLearnerApp.MANIFEST);
        connect(app.url());
        error(post(run).content("{\"version\":1}"), "INTEGRATION_VERSION_CONFLICT");
        error(request(), "CAPABILITY_NOT_DECLARED");
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        error(request(), "PROJECT_ARCHIVED");
        assertThat(app.calls()).isEqualTo(before + 1);
        assertThat(send(get(history), 200).size()).isZero();
    }

    @Test
    void incidentPreflightRequiresCurrentEvidenceAndNeverInitiatesLearnerActions() throws Exception {
        String url = "/api/v1/projects/" + project + "/incidents/preflight";
        var integrationBefore = connect(app.url());
        assertThat(send(get(url), 200).at("/incidents/0/reason").asString()).isEqualTo("NO_ACCEPTANCE_RUN");
        var first = execute();
        int calls = app.calls();
        var updatedAt = projects.get(project).getUpdatedAt();
        var response = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        var ready = json.readTree(response.getContentAsByteArray());
        assertThat(ready.get("latestRunId")).isEqualTo(first.get("runId"));
        assertThat(ready.get("ready").asInt()).isEqualTo(2);
        assertThat(ready.get("unsupported").asInt()).isOne();
        assertThat(ready.get("executionEnabled").asBoolean()).isFalse();
        assertThat(ready.at("/incidents/0/status").asString()).isEqualTo("READY");
        assertThat(ready.at("/incidents/1/status").asString()).isEqualTo("READY");
        assertThat(ready.at("/incidents/2/status").asString()).isEqualTo("UNSUPPORTED");
        assertThat(ready.toString()).doesNotContain("expected", "evidence", "plan", "applicationVersion",
                "RETRY_CREATE", "RACE_SEAT", "DELAY_NOTIFICATION", "seatId", app.url());
        assertThat(send(get(url), 200)).isEqualTo(ready);
        assertThat(send(get(integration), 200)).isEqualTo(integrationBefore);
        assertThat(send(get(history), 200).size()).isOne();
        assertThat(projects.get(project).getUpdatedAt()).isEqualTo(updatedAt);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_execution WHERE project_id = ?", Long.class,
                project)).isZero();
        assertThat(app.calls()).isEqualTo(calls);

        // 另一项目没有报告，不能借用当前项目的通过结果。
        long other = projects.create(new CreateProjectRequest("另一家自习室", "study-room")).getId();
        var otherResult = send(get("/api/v1/projects/" + other + "/incidents/preflight"), 200);
        assertThat(otherResult.get("latestRunId").isNull()).isTrue();
        assertThat(otherResult.get("ready").asInt()).isZero();
        assertThat(app.calls()).isEqualTo(calls);

        var next = send(post(integration + "/check").content("{\"version\":2}"), 200);
        assertThat(next.get("version").asInt()).isEqualTo(3);
        var stale = send(get(url), 200);
        assertThat(stale.get("ready").asInt()).isZero();
        assertThat(stale.at("/incidents/0/reason").asString()).isEqualTo("STALE_ACCEPTANCE");
        assertThat(stale.get("latestRunId")).isEqualTo(first.get("runId"));
        assertThat(app.calls()).isEqualTo(calls + 1);
    }

    @Test
    void incidentPreflightMatchesEachPlanAgainstTheLatestReportWithoutUsingOlderPasses() throws Exception {
        String url = "/api/v1/projects/" + project + "/incidents/preflight";
        connect(app.url());
        execute();
        var latest = execute();
        var id = latest.get("runId").asString();
        int calls = app.calls();
        // 缺少需求快照的早期报告仍有逐项验收证据，但场景、套件和应用版本必须一致。
        jdbc.update("UPDATE acceptance_run SET requirement_snapshot = NULL WHERE run_id = ?", id);
        assertThat(send(get(url), 200).get("ready").asInt()).isEqualTo(2);
        for (String change : List.of("application_version = 'different'", "suite_version = 'different'",
                "scenario_revision = 1")) {
            jdbc.update("UPDATE acceptance_run SET " + change + " WHERE run_id = ?", id);
            assertThat(send(get(url), 200).at("/incidents/1/reason").asString()).isEqualTo("STALE_ACCEPTANCE");
            jdbc.update("UPDATE acceptance_run SET application_version = ?, suite_version = ?, "
                            + "scenario_revision = ? WHERE run_id = ?", latest.get("applicationVersion").asString(),
                    latest.get("suiteVersion").asString(), latest.get("scenarioRevision").asInt(), id);
        }
        // 模拟新报告缺少重放用例。不能回退到上一次的通过结果，也不影响抢座所需的证据。
        int replay = latest.get("checks").valueStream().map(c -> c.get("id").asString()).toList().indexOf("REPLAY_CREATE");
        assertThat(replay).isNotNegative();
        jdbc.update("UPDATE acceptance_run SET evidence = JSON_SET(evidence, ?, 'OTHER_CHECK') WHERE run_id = ?",
                "$.checks[" + replay + "].id", id);
        var result = send(get(url), 200);
        assertThat(result.get("latestRunId").asString()).isEqualTo(id);
        assertThat(result.get("ready").asInt()).isOne();
        assertThat(result.get("blocked").asInt()).isOne();
        assertThat(result.get("unsupported").asInt()).isOne();
        assertThat(result.at("/incidents/0/unpassedCaseIds").valueStream().map(JsonNode::asString).toList())
                .containsExactly("REPLAY_CREATE");
        assertThat(result.at("/incidents/1/status").asString()).isEqualTo("READY");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void aFullRoomBlocksTheRunWithoutCreatingOrCancellingAnything() throws Exception {
        connect(app.url());
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            var response = forward(exchange);
            new Reply(response.status(), response.body().replaceFirst("\\[\"S001\"[^]]*]", "[]")).send(exchange);
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(step(report, "SELECT_SEAT").get("code").asString()).isEqualTo("NO_AVAILABLE_SEAT");
        assertThat(report.get("skipped").asInt()).isEqualTo(11);
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        var preflight = send(get("/api/v1/projects/" + project + "/incidents/preflight"), 200);
        assertThat(preflight.get("ready").asInt()).isZero();
        assertThat(preflight.at("/incidents/1/reason").asString()).isEqualTo("CASES_NOT_PASSED");
        assertThat(preflight.at("/incidents/1/unpassedCaseIds").valueStream().map(JsonNode::asString).toList())
                .contains("SELECT_SEAT", "REJECT_OVERLAP", "RELEASE").doesNotContain("REPLAY_CREATE");
        assertThat(writes).hasValue(0);
    }

    @Test
    void aWrongWindowBoundaryFailsEvenWhenAllOtherChecksAndCleanupPass() throws Exception {
        connect(app.url());
        String root = "/api/v1/projects/" + project;
        var chat = send(post("/api/v1/chat").content(json.writeValueAsBytes(
                Map.of("projectId", project, "message", "最多可以提前几天预约？"))), 200);
        var draft = send(post(root + "/requirements/extract").content(json.writeValueAsBytes(
                Map.of("sessionId", chat.get("sessionId").asString()))), 200).at("/created/0");
        String item = root + "/requirements/" + draft.get("id").asLong();
        send(post(item + "/confirm").content("{\"version\":1}"), 200);
        var offered = send(get(item + "/acceptance-cases"), 200);
        send(put(item + "/acceptance-cases").content(json.writeValueAsBytes(Map.of(
                "requirementVersion", 2, "suiteVersion", offered.get("suiteVersion"), "mappingVersion", 0,
                "caseIds", offered.get("suggestedCaseIds")))), 200);
        var passing = execute();
        String current = root + "/acceptance/coverage";
        var original = send(get(current), 200);
        assertThat(original.get("passed").asInt()).isOne();
        var first = new AtomicBoolean(true);
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/available") && first.getAndSet(false)) {
                new Reply(422, "{\"code\":\"OUTSIDE_BOOKING_WINDOW\"}").send(exchange);
            } else {
                forward(exchange).send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("FAILED");
        assertThat(report.get("passed").asInt()).isEqualTo(14);
        assertThat(step(report, "LAST_BOOKABLE_DAY").get("code").asString()).isEqualTo("OUTSIDE_BOOKING_WINDOW");
        assertThat(step(report, "REBOOK").get("status").asString()).isEqualTo("PASSED");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        var regression = send(get(current), 200);
        assertThat(regression.get("runId")).isEqualTo(report.get("runId"));
        assertThat(regression.get("failed").asInt()).isOne();
        assertThat(regression.at("/requirements/0/status").asString()).isEqualTo("FAILED");
        assertThat(regression.at("/requirements/0/checks/0")).isEqualTo(step(report, "LAST_BOOKABLE_DAY"));
        // 日期边界与这两项演练的前置用例无关，不能一律按整轮状态阻塞。
        var preflight = send(get(root + "/incidents/preflight"), 200);
        assertThat(preflight.get("latestRunId")).isEqualTo(report.get("runId"));
        assertThat(preflight.get("ready").asInt()).isEqualTo(2);
        assertThat(send(get(history + "/" + passing.get("runId").asString() + "/coverage"), 200))
                .isEqualTo(original);
    }

    @Test
    void aLongerCancellationNoticeBlocksThisSlotInsteadOfGradingTheNegotiablePolicy() throws Exception {
        connect(app.url());
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                new Reply(422, "{\"code\":\"CANCELLATION_TOO_LATE\"}").send(exchange);
            } else {
                forward(exchange).send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(report.get("failed").asInt()).isZero();
        assertThat(step(report, "CANCEL").get("code").asString()).isEqualTo("CANCELLATION_TOO_LATE");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(report.at("/cleanup/pending").size()).isOne();
    }

    @Test
    void reportsTheWrongBusinessErrorAndStillReleasesTheFirstBooking() throws Exception {
        connect(app.url());
        var before = seats();
        app.handle(exchange -> {
            var reply = forward(exchange);
            new Reply(reply.status(), reply.body().replace("SEAT_CONFLICT", "REQUEST_ID_CONFLICT")).send(exchange);
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("FAILED");
        assertThat(step(report, "REJECT_OVERLAP").get("code").asString()).isEqualTo("REQUEST_ID_CONFLICT");
        assertThat(step(report, "REBOOK").get("status").asString()).isEqualTo("SKIPPED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(seats()).isEqualTo(before);
    }

    @Test
    void catchesAnApplicationThatAcceptsBothBookingsAndCleansBoth() throws Exception {
        connect(app.url());
        var extra = new AtomicReference<String>();
        var cancelled = new AtomicBoolean();
        app.handle(exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.contains("/reservations/broken")) {
                if (path.endsWith("/cancel")) {
                    cancelled.set(true);
                }
                new Reply(200, cancelled.get() ? extra.get().replace("CONFIRMED", "CANCELLED") : extra.get()).send(exchange);
                return;
            }
            var response = forward(exchange);
            if (response.status() == 201) {
                extra.set(response.body().replaceFirst("\"reservationId\":\"[^\"]+\"", "\"reservationId\":\"broken\"")
                        .replace("-first\"", "-overlap\"").replace("-a\"", "-b\"")
                        .replace("09:00", "09:30").replace("10:00", "10:30"));
            }
            if (response.status() == 409) {
                new Reply(201, extra.get()).send(exchange);
            } else {
                response.send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("FAILED");
        assertThat(step(report, "REJECT_OVERLAP").get("code").asString()).isEqualTo("EXPECTED_REJECTION");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isEqualTo(2);
        assertThat(cancelled).isTrue();
    }

    @Test
    void catchesFakeCancellationsAndReportsTheUnresolvedOriginalWithoutBlindRetries() throws Exception {
        connect(app.url());
        var created = new AtomicReference<String>();
        var attempts = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                attempts.incrementAndGet();
                new Reply(200, created.get().replace("CONFIRMED", "CANCELLED")).send(exchange);
                return;
            }
            var response = forward(exchange);
            if (response.status() == 201) {
                created.set(response.body());
            }
            response.send(exchange);
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("FAILED");
        assertThat(step(report, "QUERY_CANCELLED").get("code").asString()).isEqualTo("RESERVATION_MISMATCH");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(report.at("/cleanup/pending/0/reservationId")).isEqualTo(json.readTree(created.get()).get("reservationId"));
        assertThat(attempts).hasValue(2);
    }

    @Test
    void allBusinessChecksPassingIsInsufficientIfTheLastBookingCannotBeReleased() throws Exception {
        connect(app.url());
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/cancel") && cancellations.incrementAndGet() == 3) {
                new Reply(500, "private-details").send(exchange);
            } else {
                forward(exchange).send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("passed").asInt()).isEqualTo(15);
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isOne();
        assertThat(report.at("/cleanup/pending/0/code").asString()).isEqualTo("APPLICATION_UNAVAILABLE");
        assertThat(report.at("/cleanup/pending/0/customerId").asString()).endsWith("-b");
        assertThat(cancellations).hasValue(3);
    }

    @Test
    void aSeatThatStaysOccupiedAfterCleanupBlocksSuccessWithoutTouchingOtherBookings() throws Exception {
        connect(app.url());
        var cancellations = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/cancel")) {
                cancellations.incrementAndGet();
            }
            var reply = forward(exchange);
            if (cancellations.get() == 3 && exchange.getRequestURI().getPath().endsWith("/available")) {
                new Reply(200, reply.body().replace("\"S001\",", "")).send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("passed").asInt()).isEqualTo(15);
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(report.at("/cleanup/verifiedCancelled").asInt()).isEqualTo(2);
        assertThat(report.at("/cleanup/seatCheck").asString()).isEqualTo("NOT_AVAILABLE");
        var pending = send(get(history).param("cleanupStatus", "REVIEW_REQUIRED").param("status", "BLOCKED"), 200);
        assertThat(pending.size()).isOne();
        assertThat(pending.at("/0/runId")).isEqualTo(report.get("runId"));
        assertThat(send(get(history).param("cleanupStatus", "VERIFIED"), 200).size()).isZero();
        assertThat(cancellations).hasValue(3);
    }

    @Test
    void changedManifestBeforeFirstWriteNeverLeavesAnUnsentRequestInTheCleanupList() throws Exception {
        connect(app.url());
        var queries = new AtomicInteger();
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/available")) {
                queries.incrementAndGet();
            }
            if (queries.get() == 4 && exchange.getRequestURI().getPath().endsWith("/manifest")) {
                new Reply(200, MockLearnerApp.MANIFEST).send(exchange);
            } else {
                forward(exchange).send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(step(report, "CREATE").get("code").asString()).isEqualTo("INTEGRATION_RECHECK_REQUIRED");
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("NOT_NEEDED");
        assertThat(report.at("/cleanup/pending").size()).isZero();
    }

    @Test
    void lostCreationReplyIsNotRetriedOrReportedAsClean() throws Exception {
        connect(app.url());
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
                new Reply(500, "private-details").send(exchange);
            } else {
                reply.send(exchange);
            }
        });
        var report = execute();
        assertThat(report.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(step(report, "CREATE").get("code").asString()).isEqualTo("APPLICATION_UNAVAILABLE");
        assertThat(report.at("/cleanup/pending/0/requestId").asString()).contains(report.get("runId").asString());
        assertThat(report.at("/cleanup/pending/0/reservationId").isNull()).isTrue();
        assertThat(report.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        var preflight = send(get("/api/v1/projects/" + project + "/incidents/preflight"), 200);
        assertThat(preflight.get("ready").asInt()).isZero();
        assertThat(preflight.at("/incidents/0/reason").asString()).isEqualTo("CLEANUP_REQUIRED");
        assertThat(writes).hasValue(1);
    }

    @Test
    void anUnbindDuringARunCannotRedirectCleanupAndTheProjectIsUnlockedAfterward() throws Exception {
        connect(app.url());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var writes = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                writes.incrementAndGet();
            }
            var reply = forward(exchange);
            if (writes.get() == 1 && exchange.getRequestURI().getPath().endsWith("/manifest")) {
                entered.countDown();
                try {
                    release.await(8, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            reply.send(exchange);
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = executor.submit(this::execute);
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                error(request(), "ACCEPTANCE_IN_PROGRESS");
                send(delete(integration).param("version", "2"), 200);
            } finally {
                release.countDown();
            }
            var result = pending.get(6, TimeUnit.SECONDS);
            assertThat(result.get("status").asString()).isEqualTo("BLOCKED");
            assertThat(step(result, "REPLAY_CREATE").get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
            assertThat(result.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
            assertThat(result.at("/cleanup/pending").size()).isOne();
            assertThat(result.at("/cleanup/pending/0/reservationId").asString()).isNotBlank();
            assertThat(writes).hasValue(1);
        }
        error(request(), "INTEGRATION_VERSION_CONFLICT");
    }

    @Test
    void historyTracksRegressionsAndFixesAcrossApplicationUpgradesAndSurvivesArchive() throws Exception {
        connect(app.url());
        var first = execute();
        // 第二版应用把座位冲突误报成请求编号冲突。两者都是 409，只有前者满足验收要求。
        var broken = new AtomicBoolean(true);
        app.handle(exchange -> {
            var response = forward(exchange);
            String body = response.body().replace("0.2.0", "1.1.0");
            if (broken.get()) {
                body = body.replace("SEAT_CONFLICT", "REQUEST_ID_CONFLICT");
            }
            new Reply(response.status(), body).send(exchange);
        });
        var updated = send(post(integration + "/check").content("{\"version\":2}"), 200);
        assertThat(updated.get("version").asInt()).isEqualTo(3);
        var second = send(post(run).content("{\"version\":3}"), 200);
        assertThat(second.get("status").asString()).isEqualTo("FAILED");
        broken.set(false);
        var third = send(post(run).content("{\"version\":3}"), 200);
        assertThat(third.get("status").asString()).isEqualTo("PASSED");
        send(delete(integration).param("version", "3"), 200);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        int calls = app.calls();

        var page = send(get(history).param("limit", "2"), 200);
        assertThat(page.size()).isEqualTo(2);
        assertThat(page.at("/0/runId")).isEqualTo(third.get("runId"));
        assertThat(page.at("/1/runId")).isEqualTo(second.get("runId"));
        assertThat(page.get(0).propertyNames()).doesNotContain("checks", "cleanup", "evidence", "seatId", "slot", "id");
        assertThat(page.at("/1/cleanupStatus").asString()).isEqualTo("VERIFIED");
        assertThat(page.at("/1/startedAt")).isEqualTo(second.get("startedAt"));
        var tail = send(get(history).param("offset", "2").param("limit", "1"), 200);
        assertThat(tail.at("/0/runId")).isEqualTo(first.get("runId"));
        assertThat(send(get(history).param("offset", "3"), 200).size()).isZero();
        var filtered = send(get(history).param("applicationVersion", "1.1.0").param("status", "FAILED")
                .param("cleanupStatus", "VERIFIED"), 200);
        assertThat(filtered.size()).isOne();
        assertThat(filtered.at("/0/runId")).isEqualTo(second.get("runId"));
        assertThat(send(get(history).param("applicationVersion", "1.1.0"), 200).size()).isEqualTo(2);
        for (var report : List.of(first, second, third)) {
            assertThat(send(get(history + "/" + report.get("runId").asString()), 200)).isEqualTo(report);
        }

        var regression = compare(first, second, 200);
        assertThat(regression.at("/from/applicationVersion")).isEqualTo(first.get("applicationVersion"));
        assertThat(regression.at("/to/applicationVersion").asString()).isEqualTo("1.1.0");
        assertThat(regression.at("/to/integrationVersion").asInt()).isEqualTo(3);
        assertThat(regression.get("regressed").asInt()).isOne();
        assertThat(regression.get("fixed").asInt()).isZero();
        assertThat(regression.at("/differences/0/id").asString()).isEqualTo("REJECT_OVERLAP");
        assertThat(regression.at("/differences/0/change").asString()).isEqualTo("REGRESSED");
        assertThat(regression.at("/differences/0/after/code").asString()).isEqualTo("REQUEST_ID_CONFLICT");
        assertThat(regression.at("/differences/1/change").asString()).isEqualTo("NOW_SKIPPED");
        var fix = compare(second, third, 200);
        assertThat(fix.get("fixed").asInt()).isOne();
        assertThat(fix.get("regressed").asInt()).isZero();
        assertThat(fix.get("passedDelta").asInt()).isEqualTo(7);
        assertThat(fix.get("unchanged").asInt()).isEqualTo(8);
        assertThat(fix.at("/differences/0/change").asString()).isEqualTo("FIXED");
        assertThat(fix.at("/differences/0/after/code").asString()).isEqualTo("SEAT_CONFLICT");
        assertThat(fix.at("/differences/1/change").asString()).isEqualTo("RESUMED");
        assertThat(compare(first, third, 200).get("differences").size()).isZero();
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void hidesOtherProjectsReportsAndRejectsAmbiguousComparisonParameters() throws Exception {
        connect(app.url());
        var first = execute();
        var second = execute();
        var id = first.get("runId").asString();
        var targetId = second.get("runId").asString();
        int calls = app.calls();
        var other = projects.create(new CreateProjectRequest("独立项目", "study-room")).getId();
        String foreign = "/api/v1/projects/" + other + "/acceptance/runs";
        assertThat(send(get(foreign), 200).size()).isZero();
        assertThat(send(get(foreign + "/" + id), 404).get("code").asString()).isEqualTo("ACCEPTANCE_RUN_NOT_FOUND");
        assertThat(send(get(foreign + "/compare").param("fromRunId", id).param("toRunId", targetId), 404)
                .get("code").asString()).isEqualTo("ACCEPTANCE_RUN_NOT_FOUND");
        assertThat(send(get(history + "/compare").param("fromRunId", id)
                .param("toRunId", "41963f97-474d-4db6-997c-293d01ba127d"), 404).get("code").asString())
                .isEqualTo("ACCEPTANCE_RUN_NOT_FOUND");
        assertThat(send(get("/api/v1/projects/" + Long.MAX_VALUE + "/acceptance/runs"), 404)
                .get("code").asString()).isEqualTo("PROJECT_NOT_FOUND");
        compare(second, first, 400);
        compare(first, first, 400);
        send(get(history + "/compare").param("fromRunId", id), 400);
        send(get(history + "/invalid"), 400);
        send(get(history).param("status", "SKIPPED"), 400);
        send(get(history).param("cleanupStatus", "INVALID"), 400);
        send(get(history).param("applicationVersion", "bad/version"), 400);
        send(get(history).param("limit", "101"), 400);
        send(get(history).param("limit", "0"), 400);
        send(get(history).param("offset", "-1"), 400);
        jdbc.update("UPDATE acceptance_run SET suite_version = 'future' WHERE run_id = ?", targetId);
        assertThat(compare(first, second, 409).get("code").asString()).isEqualTo("ACCEPTANCE_RUNS_INCOMPATIBLE");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void theDatabaseRejectsInconsistentSummaryAndEvidence() throws Exception {
        connect(app.url());
        var report = execute();
        var id = report.get("runId").asString();
        for (String update : List.of("passed = passed - 1", "status = 'SKIPPED'", "cleanup_status = 'REVIEW_REQUIRED'",
                "evidence = JSON_OBJECT()", "evidence = JSON_REMOVE(evidence, '$.checks[0]')",
                "project_id = 9223372036854775807", "duration_ms = -1")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE acceptance_run SET " + update + " WHERE run_id = ?", id))
                    .as(update).isInstanceOf(DataAccessException.class);
        }
        assertThat(send(get(history + "/" + id), 200)).isEqualTo(report);
    }

    @Test
    void aStorageFailureReturnsTheCompletedReportWithoutRetryingTheLearner() throws Exception {
        connect(app.url());
        var posts = new AtomicInteger();
        app.handle(exchange -> {
            if ("POST".equals(exchange.getRequestMethod())) {
                posts.incrementAndGet();
            }
            forward(exchange).send(exchange);
        });
        // 此类使用独立的临时数据库。仅让本项目的一次报告 INSERT 被数据库拒绝。
        jdbc.execute("ALTER TABLE acceptance_run ADD CONSTRAINT test_refuse_run CHECK (project_id <> " + project + ")");
        try {
            var failure = send(request(), 503);
            assertThat(failure.get("code").asString()).isEqualTo("ACCEPTANCE_SAVE_FAILED");
            assertThat(failure.at("/report/runId").asString()).isNotBlank();
            assertThat(failure.at("/report/status").asString()).isEqualTo("PASSED");
            assertThat(failure.at("/report/cleanup/status").asString()).isEqualTo("VERIFIED");
            assertThat(failure.toString()).doesNotContain("test_refuse_run", "INSERT INTO");
            assertThat(send(get(history), 200).size()).isZero();
            assertThat(posts).hasValue(7);
        } finally {
            jdbc.execute("ALTER TABLE acceptance_run DROP CONSTRAINT test_refuse_run");
        }
        assertThat(execute().get("status").asString()).isEqualTo("PASSED");
        assertThat(send(get(history), 200).size()).isOne();
    }

    private JsonNode step(JsonNode report, String id) {
        return report.get("checks").valueStream().filter(item -> item.get("id").asString().equals(id))
                .findFirst().orElseThrow();
    }

    private JsonNode seats() throws Exception {
        return send(get(integration + "/study-room/seats/available").param("date", "2030-06-02")
                .param("startTime", "09:00").param("endTime", "11:00").param("version", "2"), 200);
    }

    private JsonNode connect(String url) throws Exception {
        send(put(integration).content(json.writeValueAsBytes(Map.of("version", 0, "baseUrl", url))), 200);
        var snapshot = send(post(integration + "/check").content("{\"version\":1}"), 200);
        assertThat(snapshot.get("status").asString()).isEqualTo("CONNECTED");
        return snapshot;
    }

    private MockHttpServletRequestBuilder request() {
        return post(run).content("{\"version\":2}");
    }

    private JsonNode execute() throws Exception {
        var report = send(request(), 200);
        var restored = send(get(history + "/" + report.get("runId").asString()), 200);
        assertThat(restored).isEqualTo(report);
        assertThat(report.get("total").asInt()).isEqualTo(15);
        int total = 0;
        for (var field : List.of("passed", "failed", "blocked", "skipped")) {
            int count = report.get(field).asInt();
            assertThat(report.get("checks").valueStream()
                    .filter(check -> check.get("status").asString().equalsIgnoreCase(field)).count()).isEqualTo(count);
            total += count;
        }
        assertThat(total).isEqualTo(15);
        return report;
    }

    private void error(MockHttpServletRequestBuilder request, String code) throws Exception {
        assertThat(send(request, 409).get("code").asString()).isEqualTo(code);
    }

    private JsonNode compare(JsonNode from, JsonNode to, int status) throws Exception {
        return send(get(history + "/compare").param("fromRunId", from.get("runId").asString())
                .param("toRunId", to.get("runId").asString()), status);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andExpect(status().is(expected))
                .andReturn().getResponse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("private-details");
        return json.readTree(response.getContentAsByteArray());
    }

    private record Reply(int status, String body) {
        void send(HttpExchange exchange) throws IOException {
            MockLearnerApp.send(exchange, status, "application/json", body);
        }
    }

    /** 故障用例仍执行真实业务，只在测试指定的步骤改写回执。 */
    private Reply forward(HttpExchange exchange) throws IOException {
        var uri = exchange.getRequestURI();
        var request = HttpRequest.newBuilder(sample.manifest().resolve(uri)).timeout(Duration.ofSeconds(4));
        String id = exchange.getRequestHeaders().getFirst("X-DevArena-Project-Id");
        if (id != null) {
            request.header("X-DevArena-Project-Id", id);
        }
        if ("POST".equals(exchange.getRequestMethod())) {
            request.header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(exchange.getRequestBody().readAllBytes()));
        }
        try {
            var reply = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(reply.statusCode(), reply.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }
    }
}

package com.devarena;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;

import static com.devarena.integration.service.NotificationSimulator.TOKEN_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "devarena.scenarios.path=", "devarena.scenarios.default-id=study-room", "server.address=127.0.0.1"})
class IncidentReviewIT extends StudyRoomRunTestSupport {

    @LocalServerPort
    int port;

    private String baseline;

    private void prepare() throws Exception {
        connect(app.url());
        baseline = execute().get("runId").asString();
    }

    private String drill(String topic, String expected) throws Exception {
        var report = send(post(incidents + "/" + topic + "/run").content(json.writeValueAsBytes(Map.of(
                "integrationVersion", 2, "catalogRevision", 1, "acceptanceRunId", baseline))), 200);
        assertThat(report.get("code").asString()).as(report.toString()).isEqualTo(expected);
        return report.get("runId").asString();
    }

    private JsonNode current() throws Exception {
        return send(get(incidents + "/review"), 200);
    }

    private JsonNode historical(String runId) throws Exception {
        return send(get(incidents + "/review").param("asOfRunId", runId), 200);
    }

    private String document(String runId) throws Exception {
        var request = get(incidents + "/review/document");
        if (runId != null) {
            request.param("asOfRunId", runId);
        }
        var result = mvc.perform(request).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        assertThat(result.getContentType()).startsWith("text/markdown").containsIgnoringCase("UTF-8");
        assertThat(result.getHeader("Content-Disposition")).contains("attachment", "project-" + project + "-incident-review.md");
        return result.getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void missingReportsAreNotFailuresAndUnknownOrAmbiguousScopeIsRejected() throws Exception {
        var review = current();
        assertThat(review.get("status").asString()).isEqualTo("NOT_RUN");
        assertThat(review.get("notRun").asInt()).isEqualTo(3);
        assertThat(review.get("blocked").asInt()).isZero();
        assertThat(review.at("/incidents/0/code").asString()).isEqualTo("INTEGRATION_NOT_BOUND");
        assertThat(review.at("/incidents/1/triggered").isNull()).isTrue();
        assertThat(review.at("/recommendations/0/kind").asString()).isEqualTo("PREPARE");
        assertThat(document(null)).contains("未执行 3 题", "请先绑定学员应用").doesNotContain("null");
        long tea = projects.create(new CreateProjectRequest("茶饮", "tea-shop")).getId();
        var empty = send(get("/api/v1/projects/" + tea + "/incidents/review"), 200);
        assertThat(empty.get("status").asString()).isEqualTo("NO_CATALOG");
        assertThat(empty.get("incidents").size()).isZero();
        String unknown = UUID.randomUUID().toString();
        for (var path : List.of(incidents + "/review", incidents + "/review/document")) {
            send(get(path).param("asOfRunId", ""), 400);
            send(get(path).param("asOfRunId", "1-1-1-1-1"), 400);
            send(get(path).param("asOfRunId", unknown, unknown), 400);
            send(get(path).param("status", "PASSED"), 400);
            assertThat(send(get(path).param("asOfRunId", unknown), 404).get("code").asString())
                    .isEqualTo("INCIDENT_RUN_NOT_FOUND");
        }
        send(get("/api/v1/projects/0/incidents/review"), 400);
        send(get("/api/v1/projects/9999999/incidents/review"), 404);
    }

    @Test
    void readsAllThreeRealDrillsWithoutContactingTheLearnerAndFreezesTheSelectedSaveOrder() throws Exception {
        prepare();
        assertThat(current().at("/recommendations/0/kind").asString()).isEqualTo("RUN");
        var first = drill("booking-01", "RETRY_VERIFIED");
        var partial = historical(first);
        assertThat(partial.get("notRun").asInt()).isEqualTo(2);
        assertThat(partial.get("status").asString()).isEqualTo("PARTIAL");
        var before = document(first);
        String second;
        String third;
        try (var learner = SampleLearner.start("2030-06-01T07:31", port)) {
            var pair = new CountDownLatch(2);
            app.handle(exchange -> {
                if (exchange.getRequestURI().getPath().endsWith("/reservations") && pair.getCount() > 0) {
                    pair.countDown();
                    try {
                        if (!pair.await(3, TimeUnit.SECONDS)) {
                            throw new IOException("抢座请求未同时到达");
                        }
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        throw new IOException(ex);
                    }
                }
                forward(exchange, exchange.getRequestBody().readAllBytes(), learner,
                        exchange.getRequestHeaders().getFirst(TOKEN_HEADER)).send(exchange);
            });
            second = drill("booking-02", "RACE_VERIFIED");
            third = drill("booking-03", "NOTIFICATION_DELAY_VERIFIED");
        }
        int calls = app.calls();
        var updated = projects.get(project).getUpdatedAt();
        var view = current();
        assertThat(view.get("scope").asString()).isEqualTo("CURRENT");
        assertThat(view.get("status").asString()).isEqualTo("PASSED");
        assertThat(view.get("asOfRunId").asString()).isEqualTo(third);
        assertThat(view.at("/baseline/acceptanceRunId").asString()).isEqualTo(baseline);
        for (var field : List.of("total", "runCount", "triggered", "passed")) {
            assertThat(view.get(field).asInt()).isEqualTo(3);
        }
        assertThat(view.get("recommendations").size()).isZero();
        assertThat(view.get("incidents").valueStream().map(i -> i.get("runId").asString()).toList())
                .containsExactly(first, second, third);
        assertThat(view.at("/incidents/0/evidence").toString()).contains("201 CREATED", "200 REPLAYED", "1 个预约号");
        assertThat(view.at("/incidents/1/evidence").toString()).contains("409 SEAT_CONFLICT", "共同在途", "座位冲突 1 人");
        assertThat(view.at("/incidents/2/evidence").toString()).contains("设定延迟 3000 毫秒", "等待期间的预约与创建回执一致");
        assertThat(view.toString()).doesNotContain(TOKEN_HEADER, "guest-", "receiptId", "http://", "plan",
                "expected", "baselineCaseIds", "RETRY_CREATE", "RACE_SEAT", "DELAY_NOTIFICATION");
        assertThat(historical(first)).isEqualTo(partial);
        assertThat(historical(second).get("passed").asInt()).isEqualTo(2);
        assertThat(document(first)).isEqualTo(before).doesNotContain(second, third);
        assertThat(document(null)).isEqualTo(document(third)).contains(first, second, third, baseline, "通过 3 题");
        mvc.perform(get(incidents + "/review")).andExpect(header().string("Cache-Control", "no-store"));
        assertThat(app.calls()).isEqualTo(calls);
        assertThat(projects.get(project).getUpdatedAt()).isEqualTo(updated);
        assertThat(send(get(history), 200).size()).isOne();
        assertThat(send(get(incidents + "/runs"), 200).size()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_execution WHERE project_id=?", Long.class, project))
                .isZero();
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(current()).isEqualTo(view);
    }

    @Test
    void aLaterFailureReplacesAPassAndRecoveryDoesNotRewriteThePreviousDiagnosis() throws Exception {
        prepare();
        var first = drill("booking-01", "RETRY_VERIFIED");
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations")) {
                reply = new Reply(201, reply.body());
            }
            reply.send(exchange);
        });
        var failed = drill("booking-01", "DUPLICATE_CREATION");
        // 开始时间来自报告，复盘只能按保存顺序判断先后。
        jdbc.update("UPDATE incident_run SET started_at='2000-01-01' WHERE run_id=?", failed);
        var review = current();
        assertThat(review.get("failed").asInt()).isOne();
        assertThat(review.get("passed").asInt()).isZero();
        assertThat(review.get("notRun").asInt()).isEqualTo(2);
        assertThat(review.get("status").asString()).isEqualTo("FAILED");
        assertThat(review.at("/incidents/0/previous/runId").asString()).isEqualTo(first);
        assertThat(review.at("/incidents/0/previous/change").asString()).isEqualTo("REGRESSED");
        assertThat(review.at("/incidents/0/evidence").toString()).contains("2 次创建成功", "1 个预约号");
        assertThat(review.at("/recommendations/0/kind").asString()).isEqualTo("FIX");
        assertThat(review.at("/recommendations/0/runId").asString()).isEqualTo(failed);
        assertThat(review.at("/recommendations/0/advice").asString()).contains("相同预约号", "去重");
        app.handle(exchange -> forward(exchange).send(exchange));
        var recovered = drill("booking-01", "RETRY_VERIFIED");
        assertThat(current().at("/incidents/0/previous/change").asString()).isEqualTo("RECOVERED");
        assertThat(historical(failed).at("/incidents/0")).isEqualTo(review.at("/incidents/0"));
        assertThat(document(failed)).contains("由通过转为失败", first, failed).doesNotContain(recovered);
        assertThat(document(recovered)).contains("由失败转为通过", failed, recovered);
        drill("booking-01", "RETRY_VERIFIED");
        assertThat(current().at("/incidents/0/previous/change").asString()).isEqualTo("UNCHANGED");
    }

    @Test
    void anEarlierCleanupWarningIsStillActionableAfterSuccessfulRetries() throws Exception {
        prepare();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations") && reply.status() == 200) {
                reply = new Reply(200, reply.body().replaceFirst("\"reservationId\":\"[^\"]+\"", "\"reservationId\":\"unknown\""));
            }
            reply.send(exchange);
        });
        var warning = drill("booking-01", "REPLAY_MISMATCH");
        var flagged = current();
        assertThat(flagged.get("failed").asInt()).isOne();
        assertThat(flagged.at("/recommendations/0/kind").asString()).isEqualTo("CLEANUP");
        assertThat(flagged.at("/recommendations/1/kind").asString()).isEqualTo("FIX");
        app.handle(exchange -> forward(exchange).send(exchange));
        var success = drill("booking-01", "RETRY_VERIFIED");
        var review = current();
        assertThat(review.get("status").asString()).isEqualTo("REVIEW_REQUIRED");
        assertThat(review.get("cleanupReviewCount").asInt()).isOne();
        assertThat(review.at("/incidents/0/runId").asString()).isEqualTo(success);
        assertThat(review.at("/incidents/0/cleanupStatus").asString()).isEqualTo("VERIFIED");
        assertThat(review.at("/incidents/0/cleanupReviewCount").asInt()).isOne();
        assertThat(review.at("/recommendations/0/runId").asString()).isEqualTo(warning);
        assertThat(document(null)).contains(warning, "清理待核对", success);
        var unfinished = send(get(incidents + "/runs").param("cleanupStatus", "REVIEW_REQUIRED")
                .param("status", "FAILED").param("incidentId", "booking-01"), 200);
        assertThat(unfinished.size()).isOne();
        assertThat(unfinished.at("/0/runId").asString()).isEqualTo(warning);
        assertThat(send(get(incidents + "/runs").param("cleanupStatus", "VERIFIED"), 200).at("/0/runId")
                .asString()).isEqualTo(success);
        send(get(incidents + "/runs").param("cleanupStatus", "PASSED"), 400);
    }

    @Test
    void reacceptanceAndConnectionChangesNeverCarryOverOlderPasses() throws Exception {
        prepare();
        var first = drill("booking-01", "RETRY_VERIFIED");
        var view = historical(first);
        var another = projects.create(new CreateProjectRequest("另一个项目", "study-room")).getId();
        String other = "/api/v1/projects/" + another + "/incidents/review";
        for (var path : List.of(other, other + "/document")) {
            assertThat(send(get(path).param("asOfRunId", first), 404).get("code").asString())
                    .isEqualTo("INCIDENT_RUN_NOT_FOUND");
        }
        baseline = execute().get("runId").asString();
        var fresh = current();
        assertThat(fresh.get("status").asString()).isEqualTo("NOT_RUN");
        assertThat(fresh.at("/baseline/acceptanceRunId").asString()).isEqualTo(baseline);
        assertThat(fresh.get("runCount").asInt()).isZero();
        var second = drill("booking-01", "RETRY_VERIFIED");
        assertThat(current().at("/incidents/0/previous").isNull()).isTrue();
        send(post(integration + "/check").content("{\"version\":2}"), 200);
        assertThat(current().at("/incidents/0/code").asString()).isEqualTo("STALE_ACCEPTANCE");
        assertThat(current().get("baseline").isNull()).isTrue();
        assertThat(current().get("runCount").asInt()).isZero();
        assertThat(historical(first)).isEqualTo(view);
        assertThat(historical(second).get("runCount").asInt()).isOne();
    }

    @Test
    void changedManifestBlocksTheDrillWithoutDiagnosingABusinessRegression() throws Exception {
        prepare();
        var before = drill("booking-01", "RETRY_VERIFIED");
        app.reply("{}");
        var blocked = drill("booking-01", "INTEGRATION_RECHECK_REQUIRED");
        var review = current();
        assertThat(review.get("status").asString()).isEqualTo("BLOCKED");
        assertThat(review.get("triggered").asInt()).isZero();
        assertThat(review.get("failed").asInt()).isZero();
        assertThat(review.get("blocked").asInt()).isOne();
        assertThat(review.at("/incidents/0/previous/change").asString()).isEqualTo("CHANGED");
        assertThat(review.at("/incidents/0/previous/runId").asString()).isEqualTo(before);
        assertThat(review.at("/recommendations/0/kind").asString()).isEqualTo("INVESTIGATE");
        assertThat(review.at("/recommendations/0/runId").asString()).isEqualTo(blocked);
        assertThat(document(null)).contains("未核实触发", "复核清单").doesNotContain("由通过转为失败");
    }

    @Test
    void oldCatalogReportsNeverInventAMissingTopicOrReuseTheLatestCatalog() throws Exception {
        prepare();
        String id = drill("booking-01", "RETRY_VERIFIED");
        jdbc.update("""
                UPDATE incident_run SET catalog_revision=77,
                    report=JSON_SET(report,'$.catalogRevision',77,'$.title',?,'$.message',?)
                WHERE run_id=?
                """, "旧题目\n## 假标题 ![图片](https://example.com/a)<img>", "private-details", id);
        assertThat(current().get("runCount").asInt()).isZero();
        var review = historical(id);
        assertThat(review.get("scope").asString()).isEqualTo("RECORDED_ONLY");
        assertThat(review.get("total").isNull()).isTrue();
        assertThat(review.get("notRun").isNull()).isTrue();
        assertThat(review.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(review.get("incidents").size()).isOne();
        assertThat(document(id)).contains("旧题目", "原目录不可用")
                .doesNotContain("\n## 假标题", "![图片]", "<img>", "private-details", "booking-02", "booking-03");
    }

    @Test
    void damagedMostRecentEvidenceIsAnErrorAndCannotBeReplacedByAnOlderPass() throws Exception {
        prepare();
        var first = drill("booking-01", "RETRY_VERIFIED");
        var last = drill("booking-01", "RETRY_VERIFIED");
        var snapshot = jdbc.queryForObject("SELECT report FROM incident_run WHERE run_id=?", String.class, last);
        jdbc.update("UPDATE incident_run SET report=JSON_SET(report,'$.attempts[0].code','REPLAYED') WHERE run_id=?", last);
        assertThat(send(get(incidents + "/review"), 500).get("code").asString()).isEqualTo("INCIDENT_REPORT_INVALID");
        jdbc.update("UPDATE incident_run SET report=JSON_SET(?, '$.baseline.applicationVersion','other') WHERE run_id=?",
                snapshot, last);
        assertThat(send(get(incidents + "/review"), 500).get("code").asString()).isEqualTo("INCIDENT_REPORT_INVALID");
        jdbc.update("UPDATE incident_run SET report=JSON_REMOVE(?,'$.queriedReservation') WHERE run_id=?", snapshot, last);
        for (var path : List.of(incidents + "/review", incidents + "/review/document")) {
            assertThat(send(get(path), 500).get("code").asString()).isEqualTo("INCIDENT_REPORT_INVALID");
            assertThat(send(get(path).param("asOfRunId", last), 500).get("code").asString())
                    .isEqualTo("INCIDENT_REPORT_INVALID");
        }
        assertThat(historical(first).get("passed").asInt()).isOne();
    }
}

package com.devarena;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.project.dto.CreateProjectRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** 使用真实 7 天参考应用和固定的上海日期 2030-06-01，检查送审、执行、存档和基准失效。 */
class BookingWindowChangeIT extends StudyRoomRunTestSupport {

    private String root;
    private String changes;
    private String plan;
    private long requirement;

    @BeforeEach
    void confirmWindow() throws Exception {
        root = "/api/v1/projects/" + project;
        changes = root + "/change-requests";
        plan = root + "/acceptance/plan";
        requirement = confirm("最多可以提前几天预约？");
    }

    @Test
    void onlyAnExplicitApprovalMovesBothBoundariesAndInvalidatesOldEvidence() throws Exception {
        connect(app.url());
        map(2);
        long rejected = submit(2, 0, 7, 5);
        assertThat(rule().get("maxDaysAhead").asInt()).isEqualTo(7);
        send(post(changes + "/" + rejected + "/reject").content("""
                {"version":2,"reason":"仍按原计划"}
                """), 200);
        assertThat(rule().get("ruleChangeId").asLong()).isZero();
        long id = submit(2, 0, 7, 10);
        assertThat(ask(project)).contains("第 7 天").doesNotContain("第 10 天");
        var before = execute();
        assertThat(before.get("passed").asInt()).isEqualTo(15);
        assertThat(before.get("ruleChangeId").asLong()).isZero();
        var coverage = read(root + "/acceptance/coverage");
        assertThat(coverage.get("passed").asInt()).isOne();
        assertThat(read(incidents + "/preflight").get("ready").asInt()).isEqualTo(3);

        var approved = approve(id, 2);
        assertThat(approved.at("/bookingWindowChange/toDays").asInt()).isEqualTo(10);
        assertThat(ask(project)).contains("第 10 天").doesNotContain("第 7 天");
        var preview = read(plan);
        assertThat(preview.at("/bookingWindowRule/ruleChangeId").asLong()).isEqualTo(id);
        assertThat(preview.at("/bookingWindowRule/requirementId").asLong()).isEqualTo(requirement);
        assertThat(preview.at("/bookingWindowRule/requirementVersion").asInt()).isEqualTo(3);
        assertThat(preview.at("/suite/cases/0/expected").asString()).contains("第 10 天");
        assertThat(preview.at("/suite/cases/1/expected").asString()).contains("第 11 天");
        assertThat(read(root + "/review").at("/verification/state").asString()).isEqualTo("STALE");
        assertThat(read(root + "/review/score").at("/verification/coverage/reason").asString())
                .isEqualTo("RULE_CHANGED");
        assertThat(read(incidents + "/preflight").at("/incidents/0/reason").asString()).isEqualTo("STALE_ACCEPTANCE");
        assertThat(read(root + "/acceptance/coverage").get("uncovered").asInt()).isOne();
        map(3);
        assertThat(read(root + "/acceptance/coverage").at("/requirements/0/reason").asString())
                .isEqualTo("RULE_CHANGED");
        int calls = app.calls();
        error(post(run).content("{\"version\":2,\"ruleChangeId\":0}"), "ACCEPTANCE_RULE_CHANGED");
        send(post(run).content("{\"version\":2,\"maxDaysAhead\":7}"), 400);
        assertThat(app.calls()).isEqualTo(calls);

        var changed = execute();
        assertThat(changed.get("ruleChangeId").asLong()).isEqualTo(id);
        assertThat(changed.get("maxDaysAhead").asInt()).isEqualTo(10);
        assertThat(changed.at("/checks/0/slot/date").asString()).isEqualTo("2030-06-11");
        assertThat(changed.at("/checks/1/slot/date").asString()).isEqualTo("2030-06-12");
        assertThat(changed.at("/checks/0/expected")).isEqualTo(preview.at("/suite/cases/0/expected"));
        assertThat(changed.at("/checks/0/code").asString()).isEqualTo("OUTSIDE_BOOKING_WINDOW");
        assertThat(changed.at("/checks/1/status").asString()).isEqualTo("PASSED");
        assertThat(changed.get("passed").asInt()).isEqualTo(14);
        assertThat(changed.at("/cleanup/status").asString()).isEqualTo("VERIFIED");
        assertThat(read(root + "/acceptance/coverage").get("failed").asInt()).isOne();
        assertThat(read(history + "/" + before.get("runId").asString() + "/coverage")).isEqualTo(coverage);
        assertThat(read(history + "/" + before.get("runId").asString())).isEqualTo(before);
        var diff = compare(before, changed);
        assertThat(diff.get("differences").valueStream().map(d -> d.get("change").asString()).toList())
                .containsExactly("RULE_CHANGED", "RULE_CHANGED");
        assertThat(diff.get("regressed").asInt()).isZero();
        assertThat(diff.get("unchanged").asInt()).isEqualTo(13);
        assertThat(read(history).at("/0/ruleChangeId").asLong()).isEqualTo(id);

        long other = projects.create(new CreateProjectRequest("另一家门店", "study-room")).getId();
        assertThat(ask(other)).contains("第 7 天").doesNotContain("第 10 天");
        assertThat(read("/api/v1/projects/" + other + "/acceptance/plan").at("/bookingWindowRule/maxDaysAhead")
                .asInt()).isEqualTo(7);
        var text = send(post(changes).content(json.writeValueAsBytes(Map.of(
                "requirementId", requirement, "version", 3, "description", "允许提前 12 天。",
                "reason", "讨论延长", "impact", "只更正文档"))), 201);
        approve(text.get("id").asLong(), 3);
        assertThat(rule().get("ruleChangeId").asLong()).isEqualTo(id);
        long restored = submit(4, id, 10, 7);
        approve(restored, 4);
        assertThat(rule().get("ruleChangeId").asLong()).isEqualTo(restored);
        error(post(changes).content(proposal(requirement, 5, window(0, 7, 9))), "ACCEPTANCE_RULE_CHANGED");
        var last = execute();
        assertThat(last.get("passed").asInt()).isEqualTo(15);
        assertThat(last.get("maxDaysAhead").asInt()).isEqualTo(7);
        assertThat(last.get("ruleChangeId").asLong()).isEqualTo(restored);
        assertThat(read(history + "/" + changed.get("runId").asString())).isEqualTo(changed);
    }

    @Test
    void malformedOrConflictingProposalsNeverChangeTheProjectRule() throws Exception {
        for (var value : List.of("0", "-1", "31", "7", "10.5", "\"10\"", "null", "true")) {
            send(post(changes).content(proposal(requirement, 2, "{\"baseChangeId\":0,\"fromDays\":7,\"toDays\":"
                    + value + "}")), 400);
        }
        for (var invalid : List.of("{}", "{\"fromDays\":7,\"toDays\":9}",
                "{\"baseChangeId\":0,\"fromDays\":7,\"toDays\":9,\"opensAt\":\"09:00\"}")) {
            send(post(changes).content(proposal(requirement, 2, invalid)), 400);
        }
        error(post(changes).content(proposal(requirement, 2, window(1, 7, 10))), "ACCEPTANCE_RULE_CHANGED");
        error(post(changes).content(proposal(requirement, 2, window(0, 6, 10))), "ACCEPTANCE_RULE_CHANGED");
        send(post(changes).content(proposal(requirement, 2, window(0, 7, 9))
                .replace("CONSTRAINT", "PREFERENCE")), 400);
        assertThat(read(changes).isEmpty()).isTrue();
        long other = confirm("营业时间是几点到几点？");
        long id = submit(2, 0, 7, 1);
        error(post(changes).content(proposal(other, 2, window(0, 7, 30))), "WINDOW_CHANGE_PENDING");
        send(post(changes + "/" + id + "/approve").content("""
                {"version":2,"bookingWindowChange":{"baseChangeId":0,"fromDays":7,"toDays":30}}
                """), 400);
        approve(id, 2);
        assertThat(rule().get("maxDaysAhead").asInt()).isOne();
        assertThat(read(plan).at("/suite/cases/1/expected").asString()).contains("第 2 天");
        var tea = projects.create(new CreateProjectRequest("茶饮", "tea-shop")).getId();
        error(get("/api/v1/projects/" + tea + "/acceptance/plan"), "STUDY_ROOM_REQUIRED");
    }

    @Test
    void approvalDuringExecutionKeepsTheOldPlanAndMappingsTogether() throws Exception {
        connect(app.url());
        map(2);
        long id = submit(2, 0, 7, 10);
        var entered = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/available")) {
                entered.countDown();
                try {
                    resume.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            reply.send(exchange);
        });
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var task = workers.submit(this::execute);
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                approve(id, 2);
            } finally {
                resume.countDown();
            }
            var report = task.get(10, TimeUnit.SECONDS);
            assertThat(report.get("passed").asInt()).isEqualTo(15);
            assertThat(report.get("maxDaysAhead").asInt()).isEqualTo(7);
            assertThat(read(history + "/" + report.get("runId").asString() + "/coverage")
                    .at("/requirements/0/requirementVersion").asInt()).isEqualTo(2);
            assertThat(read(root + "/review").at("/verification/state").asString()).isEqualTo("STALE");
        }
    }

    @Test
    void oldRowsWithNoSnapshotStayReadableWithoutGuessingHistoricalDays() throws Exception {
        connect(app.url());
        var before = execute();
        jdbc.update("""
                UPDATE acceptance_run SET max_days_ahead = NULL, rule_change_id = NULL,
                    evidence = JSON_SET(evidence, '$.checks[0].expected', '最后一个允许预约的日期仍可查询',
                        '$.checks[1].expected', '再晚一天返回 422 OUTSIDE_BOOKING_WINDOW')
                WHERE project_id = ?
                """, project);
        var old = read(history + "/" + before.get("runId").asString());
        assertThat(old.has("maxDaysAhead")).isFalse();
        assertThat(read(incidents + "/preflight").get("ready").asInt()).isEqualTo(3);
        approve(submit(2, 0, 7, 3), 2);
        assertThat(read(incidents + "/preflight").get("ready").asInt()).isZero();
        var reduced = execute();
        assertThat(reduced.at("/checks/1/status").asString()).isEqualTo("FAILED");
        assertThat(reduced.at("/checks/1/slot/date").asString()).isEqualTo("2030-06-05");
        assertThat(compare(old, reduced).get("regressed").asInt()).isZero();
        assertThat(read(history + "/" + before.get("runId").asString())).isEqualTo(old);
    }

    private String ask(long projectId) throws Exception {
        return send(post("/api/v1/chat").content(json.writeValueAsBytes(
                Map.of("projectId", projectId, "message", "最远可以提前几天预约？"))), 200).get("content").asString();
    }

    private long confirm(String question) throws Exception {
        var chat = send(post("/api/v1/chat").content(json.writeValueAsBytes(
                Map.of("projectId", project, "message", question))), 200);
        var draft = send(post(root + "/requirements/extract").content(json.writeValueAsBytes(
                Map.of("sessionId", chat.get("sessionId").asString()))), 200).at("/created/0");
        long id = draft.get("id").asLong();
        send(post(root + "/requirements/" + id + "/confirm").content("{\"version\":1}"), 200);
        return id;
    }

    private void map(int version) throws Exception {
        String path = root + "/requirements/" + requirement + "/acceptance-cases";
        var info = read(path);
        assertThat(info.get("suggestedCaseIds").valueStream().map(JsonNode::asString).toList())
                .containsExactly("LAST_BOOKABLE_DAY", "OUTSIDE_WINDOW");
        send(put(path).content(json.writeValueAsBytes(Map.of("requirementVersion", version,
                "suiteVersion", info.get("suiteVersion"), "mappingVersion", 0,
                "caseIds", List.of("LAST_BOOKABLE_DAY", "OUTSIDE_WINDOW")))), 200);
    }

    private JsonNode rule() throws Exception {
        return read(plan).get("bookingWindowRule");
    }

    private JsonNode read(String path) throws Exception {
        return send(get(path), 200);
    }

    private JsonNode compare(JsonNode first, JsonNode last) throws Exception {
        return send(get(history + "/compare").param("fromRunId", first.get("runId").asString())
                .param("toRunId", last.get("runId").asString()), 200);
    }

    private long submit(int version, long base, int from, int to) throws Exception {
        var result = send(post(changes).content(proposal(requirement, version, window(base, from, to))), 201);
        assertThat(result.at("/bookingWindowChange/fromDays").asInt()).isEqualTo(from);
        return result.get("id").asLong();
    }

    private JsonNode approve(long id, int version) throws Exception {
        return send(post(changes + "/" + id + "/approve").content("{\"version\":" + version + "}"), 200);
    }

    private static String proposal(long id, int version, String change) {
        return """
                {"requirementId":%d,"version":%d,"title":"假期可预约天数","description":"按照第 %d 次协商调整预约上限。",
                 "kind":"CONSTRAINT","reason":"假期预约","impact":"调整两条边界用例","bookingWindowChange":%s}
                """.formatted(id, version, version, change);
    }

    private static String window(long base, int from, int to) {
        return """
                {"baseChangeId":%d,"fromDays":%d,"toDays":%d}
                """.formatted(base, from, to);
    }
}

package com.devarena;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.devarena.acceptance.StudyRoomSuite;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProjectReviewIT extends StudyRoomRunTestSupport {

    private String base;
    private String review;
    private String events;

    @BeforeEach
    void paths() {
        base = "/api/v1/projects/" + project;
        review = base + "/review";
        events = review + "/events";
    }

    private JsonNode read(String path) throws Exception {
        var response = mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private JsonNode interview() throws Exception {
        return send(post("/api/v1/workflows/interview").content(json.writeValueAsBytes(Map.of(
                "projectId", project, "message", "最多可以提前几天预约？"))), 200);
    }

    private long confirm() throws Exception {
        long id = interview().at("/extraction/created/0/id").asLong();
        send(post(base + "/requirements/" + id + "/confirm").content("{\"version\":1}"), 200);
        return id;
    }

    private void map(long id, int version) throws Exception {
        send(put(base + "/requirements/" + id + "/acceptance-cases").content(json.writeValueAsBytes(Map.of(
                "suiteVersion", StudyRoomSuite.current().suiteVersion(), "requirementVersion", version,
                "mappingVersion", 0, "caseIds", List.of("LAST_BOOKABLE_DAY", "OUTSIDE_WINDOW")))), 200);
    }

    private long propose(long id) throws Exception {
        return send(post(base + "/change-requests").content(json.writeValueAsBytes(Map.of(
                "requirementId", id, "version", 2, "description", "在预约界面标注最晚日期",
                "reason", "补充日期展示", "impact", "需调整日期提示"))), 201).get("id").asLong();
    }

    private String drill(String runId) throws Exception {
        return send(post(incidents + "/booking-01/run").content(json.writeValueAsBytes(Map.of(
                "integrationVersion", 2, "catalogRevision", 1, "acceptanceRunId", runId))), 200).get("runId").asString();
    }

    private static List<String> findings(JsonNode result) {
        return result.get("findings").valueStream().map(item -> item.get("code").asString()).toList();
    }

    @Test
    void emptyArchivedAndUnsupportedProjectsShowMissingEvidenceWithoutInventingResults() throws Exception {
        var empty = read(review);
        assertThat(empty.at("/interviews/turns").asLong()).isZero();
        assertThat(empty.at("/executions/executionCount").asLong()).isZero();
        assertThat(empty.at("/verification/state").asString()).isEqualTo("NOT_RUN");
        assertThat(empty.at("/verification/coverage/coverageRate").isNull()).isTrue();
        assertThat(empty.at("/verification/incidents/notRun").asInt()).isEqualTo(3);
        assertThat(findings(empty)).containsExactly("NO_INTERVIEWS", "NO_CONFIRMED_REQUIREMENTS", "NO_ACCEPTANCE");
        var first = read(events);
        assertThat(first.get("events").size()).isOne();
        assertThat(first.at("/events/0/type").asString()).isEqualTo("PROJECT_CREATED");
        assertThat(first.at("/events/0/occurredAt")).isEqualTo(empty.at("/project/createdAt"));
        assertThat(first.get("nextAfter").isNull()).isTrue();
        long tea = projects.create(new CreateProjectRequest("茶饮店", "tea-shop")).getId();
        var unavailable = read("/api/v1/projects/" + tea + "/review");
        assertThat(unavailable.at("/verification/state").asString()).isEqualTo("NO_SUITE");
        assertThat(unavailable.at("/verification/coverage").isNull()).isTrue();
        assertThat(unavailable.at("/verification/incidents").isNull()).isTrue();
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(read(review).at("/project/status").asString()).isEqualTo("ARCHIVED");
        jdbc.update("UPDATE project SET scenario_revision = 99 WHERE id = ?", project);
        assertThat(read(review).at("/verification/state").asString()).isEqualTo("SCENARIO_UNAVAILABLE");
        assertThat(read(events)).isEqualTo(first);
    }

    @Test
    void tracesInterviewChangeAndAcceptanceFromActualHttpResourcesWithoutCopyingPrivateText() throws Exception {
        long requirement = confirm();
        long request = propose(requirement);
        assertThat(findings(read(review))).contains("PENDING_CHANGES");
        send(post(base + "/change-requests/" + request + "/approve").content("{\"version\":2}"), 200);
        map(requirement, 3);
        connect(app.url());
        var runId = execute().get("runId").asString();
        var drillId = drill(runId);
        var before = projects.get(project).getUpdatedAt();
        app.handle(exchange -> { throw new AssertionError("复盘不得联系学员应用"); });

        var result = read(review);
        assertThat(result.at("/interviews/turns").asInt()).isOne();
        assertThat(result.at("/interviews/analyzed").asInt()).isOne();
        assertThat(result.at("/requirements/confirmedWithSource").asInt()).isOne();
        assertThat(result.at("/changes/approved").asInt()).isOne();
        assertThat(result.at("/executions/executionCount").asInt()).isOne();
        assertThat(result.at("/verification/acceptance/runId").asString()).isEqualTo(runId);
        assertThat(result.at("/verification/acceptance/passed").asInt()).isEqualTo(15);
        assertThat(result.at("/verification/coverage/passed").asInt()).isOne();
        assertThat(result.at("/verification/incidents/acceptanceRunId").asString()).isEqualTo(runId);
        assertThat(result.at("/verification/incidents/asOfRunId").asString()).isEqualTo(drillId);
        assertThat(result.at("/verification/incidents/passed").asInt()).isOne();
        assertThat(findings(result)).containsExactly("INCIDENTS");
        var page = read(events);
        assertThat(page.get("events").size()).isEqualTo(10);
        assertThat(page + " " + result).doesNotContain("最多可以提前", "补充日期展示", "预约界面",
                "sourceQuote", "description", "customerId", "reservationId", "steps", "pendingRequests");
        var answer = read(events + "?type=INTERVIEW_TURN").at("/events/0/details/answerMessageId");
        assertThat(answer.asLong()).isPositive();
        for (var event : page.get("events")) {
            var source = event.get("source").asString();
            assertThat(source).startsWith(base);
            var detail = send(get(source), 200);
            switch (event.get("type").asString()) {
                case "INTERVIEW_TURN" -> {
                    assertThat(detail.size()).isEqualTo(2);
                    assertThat(detail.at("/1/id")).isEqualTo(answer);
                }
                case "CHANGE_REQUESTED" -> assertThat(event.get("status").asString()).isEqualTo("PENDING");
                case "CHANGE_DECIDED" -> assertThat(event.get("status").asString()).isEqualTo("APPROVED");
                case "REQUIREMENT_VERSION" -> {
                    assertThat(event.get("status")).isEqualTo(detail.at("/snapshot/status"));
                    assertThat(event.at("/details/originalMessageId")).isEqualTo(answer);
                    if (detail.get("version").asInt() == 3) {
                        assertThat(event.at("/details/changeRequestId").asLong()).isEqualTo(request);
                    }
                }
                case "INCIDENT_RUN" -> assertThat(event.at("/details/acceptanceRunId").asString()).isEqualTo(runId);
            }
        }
        assertThat(read(review)).isEqualTo(result);
        assertThat(projects.get(project).getUpdatedAt()).isEqualTo(before);
        assertThat(read(events)).isEqualTo(page);
    }

    @Test
    void aCursorMustBelongToTheProjectAndAnExplicitFilterMustMatch() throws Exception {
        confirm();
        long other = projects.create(new CreateProjectRequest("其他练习", "study-room")).getId();
        var otherEvents = "/api/v1/projects/" + other + "/review/events";
        assertThat(read(otherEvents).get("events").size()).isOne();
        var page = read(events + "?type=REQUIREMENT_VERSION&limit=1");
        String after = page.get("nextAfter").asString();
        assertThat(after).startsWith("REQUIREMENT_VERSION-");
        assertThat(send(get(otherEvents).param("after", after), 404).get("code").asString())
                .isEqualTo("PROJECT_EVENT_NOT_FOUND");
        send(get(events).param("after", after).param("type", "INTERVIEW_TURN"), 400);
        send(get(events).param("after", after, after), 400);
        send(get(events).param("type", "INTERVIEW_TURN", "AGENT_EXECUTION"), 400);
        send(get(events).param("limit", "3", "4"), 400);
        send(get(events).param("type", "ANY"), 400);
        send(get(events).param("type", ""), 400);
        send(get(events).param("unknown", "ALL"), 400);
        send(get(review).param("asOfRunId", "123"), 400);
        for (var invalid : List.of("0", "-1", "101", "", "x")) {
            send(get(events).param("limit", invalid), 400);
        }
        for (var invalid : List.of("", "13", "XXX-1", "PROJECT_CREATED-01", "PROJECT_CREATED-0",
                "INTERVIEW_TURN-9999999999999999999", after + " ")) {
            send(get(events).param("after", invalid), 400);
        }
        for (var suffix : List.of("/review", "/review/events")) {
            send(get("/api/v1/projects/0" + suffix), 400);
            assertThat(send(get("/api/v1/projects/99999999" + suffix), 404).get("code").asString())
                    .isEqualTo("PROJECT_NOT_FOUND");
        }
    }

    @Test
    void equalTimestampsHaveStablePageBoundariesAndHistoricalSubmissionsStayPending() throws Exception {
        long id = confirm();
        var first = propose(id);
        send(post(base + "/change-requests/" + first + "/reject")
                .content("{\"version\":2,\"reason\":\"不符合实际\"}"), 200);
        var second = propose(id);
        send(post(base + "/change-requests/" + second + "/approve").content("{\"version\":2}"), 200);
        String same = "2030-01-02 03:04:05.678";
        jdbc.update("UPDATE project SET created_at=? WHERE id=?", same, project);
        jdbc.update("UPDATE message SET created_at=? WHERE project_id=?", same, project);
        jdbc.update("UPDATE agent_execution SET started_at=? WHERE project_id=?", same, project);
        jdbc.update("UPDATE requirement_change SET created_at=? WHERE requirement_id=?", same, id);
        jdbc.update("UPDATE requirement_change_request SET created_at=?, decided_at=? WHERE project_id=?",
                same, same, project);

        var all = read(events).get("events").valueStream().toList();
        assertThat(all).hasSize(10);
        assertThat(all).extracting(row -> row.get("eventId").asString()).doesNotHaveDuplicates();
        assertThat(all).extracting(row -> row.get("occurredAt").asString()).containsOnly("2030-01-02T03:04:05.678Z");
        for (int size : List.of(1, 3, 5, 10)) {
            var pages = new ArrayList<JsonNode>();
            String url = events + "?limit=" + size;
            var page = read(url);
            while (true) {
                pages.addAll(page.get("events").valueStream().toList());
                if (page.get("nextAfter").isNull()) {
                    break;
                }
                assertThat(pages.size()).isLessThan(all.size());
                var cursor = page.get("nextAfter").asString();
                assertThat(cursor).isEqualTo(pages.getLast().get("eventId").asString());
                page = read(url + "&after=" + cursor);
            }
            assertThat(pages).containsExactlyElementsOf(all);
        }
        var last = all.getLast().get("eventId").asString();
        assertThat(read(events + "?after=" + last).get("events").size()).isZero();
        var requests = read(events + "?type=CHANGE_REQUESTED").get("events");
        assertThat(requests.valueStream().map(e -> e.get("status").asString())).containsExactly("PENDING", "PENDING");
        var decisions = read(events + "?type=CHANGE_DECIDED&limit=1");
        assertThat(decisions.at("/events/0/status").asString()).isEqualTo("REJECTED");
        assertThat(decisions.at("/events/0/details/requirementVersion").asInt()).isEqualTo(2);
        var next = read(events + "?type=CHANGE_DECIDED&after=" + decisions.get("nextAfter").asString());
        assertThat(next.at("/events/0/status").asString()).isEqualTo("APPROVED");
        assertThat(next.at("/events/0/details/requirementVersion").asInt()).isEqualTo(3);
        assertThat(read(review).at("/changes/rejected").asLong()).isOne();
    }

    @Test
    void distinguishesPendingExtractionEmptySessionsAndSkippedRetriesFromInterviewTurns() throws Exception {
        send(post(base + "/conversations").content("{}"), 201);
        var first = interview();
        var session = first.at("/chat/sessionId").asString();
        send(post("/api/v1/chat").content(json.writeValueAsBytes(Map.of(
                "sessionId", session, "message", "顾客需要提前多久取消预约？这个时间能商量吗？"))), 200);
        var current = read(review);
        assertThat(current.at("/interviews/conversations").asInt()).isOne();
        assertThat(current.at("/interviews/turns").asInt()).isEqualTo(2);
        assertThat(current.at("/interviews/pending").asInt()).isOne();
        assertThat(current.at("/requirements/drafts").asInt()).isOne();
        assertThat(findings(current)).contains("DRAFTS", "PENDING_EXTRACTION");
        var turns = read(events + "?type=INTERVIEW_TURN");
        assertThat(turns.get("events").size()).isEqualTo(2);
        var pair = send(get(turns.at("/events/1/source").asString()), 200);
        assertThat(send(get(current.at("/findings/0/source").asString()), 200)).isEqualTo(pair);
        assertThat(pair.get(0).get("sequenceNo").asLong()).isEqualTo(3);
        assertThat(pair.get(1).get("sequenceNo").asLong()).isEqualTo(4);
        for (int i = 0; i < 2; i++) {
            send(post(base + "/requirements/extract").content(json.writeValueAsBytes(Map.of("sessionId", session))), 200);
        }
        var after = read(review);
        assertThat(after.at("/executions/executionCount").asInt()).isEqualTo(4);
        assertThat(after.at("/executions/skippedCount").asInt()).isOne();
        assertThat(after.at("/interviews/turns").asInt()).isEqualTo(2);
        assertThat(after.at("/interviews/analyzed").asInt()).isEqualTo(2);
        assertThat(after.at("/requirements/drafts").asInt()).isEqualTo(2);
        assertThat(findings(after)).doesNotContain("PENDING_EXTRACTION");
        assertThat(read(events + "?type=INTERVIEW_TURN")).isEqualTo(turns);
    }

    @Test
    void separatesCurrentChecksFromChangedRequirementsNewBaselinesAndHistoricPasses() throws Exception {
        long id = confirm();
        map(id, 2);
        connect(app.url());
        String runId = execute().get("runId").asString();
        var drillId = drill(runId);
        long request = propose(id);
        var pending = read(review);
        assertThat(pending.at("/verification/coverage/passed").asInt()).isOne();
        assertThat(findings(pending)).contains("PENDING_CHANGES");

        send(post(base + "/change-requests/" + request + "/approve").content("{\"version\":2}"), 200);
        var approved = read(review);
        assertThat(approved.at("/verification/coverage/uncovered").asInt()).isOne();
        assertThat(findings(approved)).contains("UNCOVERED").doesNotContain("PENDING_CHANGES");
        map(id, 3);
        var changed = read(review);
        assertThat(changed.at("/verification/coverage/notRun").asInt()).isOne();
        assertThat(changed.at("/verification/coverage/passed").asInt()).isZero();
        assertThat(changed.at("/verification/acceptance/passed").asInt()).isEqualTo(15);
        assertThat(changed.at("/verification/incidents/asOfRunId").asString()).isEqualTo(drillId);
        assertThat(findings(changed)).contains("RETEST_REQUIREMENTS");
        var nextId = execute().get("runId").asString();
        var retested = read(review);
        assertThat(retested.at("/history/acceptanceRuns").asLong()).isEqualTo(2);
        assertThat(retested.at("/history/incidentRuns").asLong()).isOne();
        assertThat(retested.at("/verification/coverage/passed").asInt()).isOne();
        assertThat(retested.at("/verification/incidents/acceptanceRunId").asString()).isEqualTo(nextId);
        assertThat(retested.at("/verification/incidents/runCount").asInt()).isZero();
        assertThat(retested.at("/verification/incidents/notRun").asInt()).isEqualTo(3);
        assertThat(findings(retested)).doesNotContain("RETEST_REQUIREMENTS");

        var history = read(events);
        send(delete(integration).param("version", "2"), 200);
        var stale = read(review);
        assertThat(stale.at("/verification/state").asString()).isEqualTo("STALE");
        assertThat(stale.at("/verification/latestRunId").asString()).isEqualTo(nextId);
        assertThat(stale.at("/verification/acceptance").isNull()).isTrue();
        assertThat(stale.at("/verification/coverage/reason").asString()).isEqualTo("INTEGRATION_CHANGED");
        assertThat(stale.at("/verification/coverage/passed").asInt()).isZero();
        assertThat(stale.at("/verification/incidents/acceptanceRunId").isNull()).isTrue();
        assertThat(findings(stale)).contains("STALE_ACCEPTANCE");
        assertThat(read(events)).isEqualTo(history);
    }

    @Test
    void legacySnapshotCannotVerifyRequirementsAndChangedAppVersionCannotCarryForwardSuccess() throws Exception {
        map(confirm(), 2);
        connect(app.url());
        var runId = execute().get("runId").asString();
        jdbc.update("UPDATE acceptance_run SET requirement_snapshot = NULL WHERE run_id = ?", runId);
        var legacy = read(review);
        assertThat(legacy.at("/verification/state").asString()).isEqualTo("CURRENT");
        assertThat(legacy.at("/verification/acceptance/passed").asInt()).isEqualTo(15);
        assertThat(legacy.at("/verification/coverage/notRun").asInt()).isOne();
        assertThat(legacy.at("/verification/coverage/passed").asInt()).isZero();
        assertThat(findings(legacy)).contains("NO_SNAPSHOT");
        jdbc.update("UPDATE acceptance_run SET application_version = '0.0.2' WHERE run_id = ?", runId);
        var obsolete = read(review);
        assertThat(obsolete.at("/verification/state").asString()).isEqualTo("STALE");
        assertThat(obsolete.at("/verification/acceptance").isNull()).isTrue();
        assertThat(obsolete.at("/verification/incidents/acceptanceRunId").isNull()).isTrue();
        jdbc.update("UPDATE acceptance_run SET evidence=JSON_SET(evidence,'$.checks[0].status','FAILED') WHERE run_id=?", runId);
        assertThat(send(get(review), 500).get("code").asString()).isEqualTo("ACCEPTANCE_REPORT_INVALID");
        assertThat(send(get(history + "/" + runId), 500).get("code").asString()).isEqualTo("ACCEPTANCE_REPORT_INVALID");
        jdbc.update("UPDATE acceptance_run SET evidence=JSON_SET(evidence,'$.checks[0]',NULL) WHERE run_id=?", runId);
        assertThat(send(get(review), 500).get("code").asString()).isEqualTo("ACCEPTANCE_REPORT_INVALID");
        assertThat(read(events + "?type=ACCEPTANCE_RUN").at("/events/0/details/runId").asString()).isEqualTo(runId);
    }

    @Test
    void keepsHistoricalCleanupWarningsVisibleAfterNewAcceptance() throws Exception {
        long requirement = confirm();
        send(put(base + "/requirements/" + requirement + "/acceptance-cases").content(json.writeValueAsBytes(Map.of(
                "suiteVersion", StudyRoomSuite.current().suiteVersion(), "requirementVersion", 2,
                "mappingVersion", 0, "caseIds", List.of("REPLAY_CREATE")))), 200);
        connect(app.url());
        var healthy = execute().get("runId").asString();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations") && reply.status() == 200) {
                reply = new Reply(200, reply.body().replaceFirst("\"reservationId\":\"[^\"]+\"", "\"reservationId\":\"bad\""));
            }
            reply.send(exchange);
        });
        var warning = drill(healthy);
        var failed = read(review);
        assertThat(failed.at("/verification/incidents/failed").asInt()).isOne();
        assertThat(failed.at("/verification/incidents/cleanupReviewCount").asInt()).isOne();
        var badRun = execute();
        assertThat(badRun.get("status").asString()).isEqualTo("FAILED");
        assertThat(badRun.at("/cleanup/status").asString()).isEqualTo("REVIEW_REQUIRED");
        var failedReview = read(review);
        assertThat(failedReview.at("/verification/coverage/failed").asInt()).isOne();
        assertThat(findings(failedReview)).contains("ACCEPTANCE_FAILED", "REQUIREMENT_CHECKS");
        app.handle(exchange -> forward(exchange).send(exchange));
        assertThat(execute().get("status").asString()).isEqualTo("PASSED");
        var after = read(review);
        assertThat(after.at("/verification/incidents/cleanupReviewCount").asInt()).isZero();
        assertThat(after.at("/history/acceptanceCleanupReviews").asLong()).isOne();
        assertThat(after.at("/history/incidentCleanupReviews").asLong()).isOne();
        assertThat(findings(after)).startsWith("ACCEPTANCE_CLEANUP", "INCIDENT_CLEANUP");
        assertThat(send(get(after.at("/findings/0/source").asString()), 200).at("/0/runId")).isEqualTo(badRun.get("runId"));
        assertThat(send(get(after.at("/findings/1/source").asString()), 200).at("/0/runId").asString()).isEqualTo(warning);
    }

    @Test
    void pagesBeyondTheMaximumPageSizeAndIgnoresUnpairedMessages() throws Exception {
        send(post(base + "/conversations").content("{}"), 201);
        jdbc.update("""
                INSERT INTO message(project_id, conversation_id, sequence_no, role, content)
                WITH RECURSIVE seq AS (SELECT 1 AS n UNION ALL SELECT n + 1 FROM seq WHERE n < 405)
                SELECT c.project_id, c.id, n, IF(MOD(n,2)=1, 'USER', 'ASSISTANT'), 'raw-answer'
                FROM seq JOIN conversation c ON c.project_id = ?
                """, project);
        jdbc.update("DELETE FROM message WHERE project_id=? AND sequence_no=1", project);
        assertThat(read(review).at("/interviews/turns").asInt()).isEqualTo(201);
        var url = events + "?type=INTERVIEW_TURN&limit=100";
        var first = read(url);
        var second = read(url + "&after=" + first.get("nextAfter").asString());
        var third = read(url + "&after=" + second.get("nextAfter").asString());
        assertThat(first.at("/events/0/details/answerSequence").asInt()).isEqualTo(4);
        assertThat(second.at("/events/0/details/answerSequence").asInt()).isEqualTo(204);
        assertThat(third.at("/events/0/details/answerSequence").asInt()).isEqualTo(404);
        assertThat(third.get("events").size()).isOne();
        assertThat(third.get("nextAfter").isNull()).isTrue();
        assertThat(first.toString()).doesNotContain("raw-answer");
    }

    @Test
    void distinguishesTheOriginalInterviewFromAChangeCitingAnotherConversation() throws Exception {
        long id = confirm();
        var reply = send(post("/api/v1/chat").content(json.writeValueAsBytes(Map.of("projectId", project,
                "message", "顾客需要提前多久取消预约？这个时间能商量吗？"))), 200);
        var answer = send(get(base + "/conversations/" + reply.get("sessionId").asString() + "/messages"), 200).get(1);
        var request = send(post(base + "/change-requests").content(json.writeValueAsBytes(Map.of(
                "requirementId", id, "version", 2, "title", "预约窗口只约束可预约日期",
                "reason", "取消提前量另外商议", "impact", "保持两条规则独立",
                "sourceMessageId", answer.get("id").asLong(), "sourceQuote", "具体时长能商量。"))), 201);
        send(post(base + "/change-requests/" + request.get("id").asLong() + "/approve").content("{\"version\":2}"), 200);
        var original = read(events + "?type=INTERVIEW_TURN").at("/events/0/details/answerMessageId");
        assertThat(original).isNotEqualTo(answer.get("id"));
        var revision = read(events + "?type=REQUIREMENT_VERSION").at("/events/2/details");
        assertThat(revision.get("originalMessageId")).isEqualTo(original);
        assertThat(revision.get("changeRequestId")).isEqualTo(request.get("id"));
        for (var type : List.of("CHANGE_REQUESTED", "CHANGE_DECIDED")) {
            var event = read(events + "?type=" + type).at("/events/0/details");
            assertThat(event.get("sourceMessageId")).isEqualTo(answer.get("id"));
            assertThat(event.get("changeRequestId")).isEqualTo(request.get("id"));
        }
        assertThat(read(review).at("/interviews/conversations").asInt()).isEqualTo(2);
    }
}

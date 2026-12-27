package com.devarena;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.devarena.execution.ExecutionMonitor;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "devarena.scenarios.path=", "devarena.scenarios.default-id=study-room", "server.address=127.0.0.1"})
class ProjectReportIT extends ProjectReviewTestSupport {

    @LocalServerPort
    int port;

    private String reports() {
        return review + "/reports";
    }

    private record Saved(String id, JsonNode feedback) {
    }

    private Saved generate() throws Exception {
        var response = mvc.perform(post(review + "/feedback").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().exists("X-Report-Id")).andReturn().getResponse();
        String id = response.getHeader("X-Report-Id");
        assertThat(UUID.fromString(id).toString()).isEqualTo(id);
        assertThat(response.getHeader(ExecutionMonitor.HEADER)).isEqualTo(id);
        assertThat(response.getHeader("Location")).isEqualTo(reports() + "/" + id);
        return new Saved(id, json.readTree(response.getContentAsByteArray()));
    }

    private JsonNode detail(Saved saved) throws Exception {
        var report = read(reports() + "/" + saved.id());
        assertThat(report.get("reportId").asString()).isEqualTo(saved.id());
        assertThat(report.get("projectId").asLong()).isEqualTo(project);
        assertThat(report.get("formatVersion").asInt()).isOne();
        assertThat(Instant.parse(report.get("createdAt").asString())).isBeforeOrEqualTo(Instant.now().plusSeconds(1));
        assertThat(report.get("feedback")).isEqualTo(saved.feedback());
        return report;
    }

    @Test
    void skipsHaveNoReportAndNeitherListNorLatestStartsAReview() throws Exception {
        var empty = read(reports());
        assertThat(empty.get("reports").size()).isZero();
        assertThat(empty.get("nextAfter").isNull()).isTrue();
        assertThat(send(get(reports() + "/latest"), 404).get("code").asString()).isEqualTo("PROJECT_REPORT_NOT_FOUND");
        assertThat(send(get(base + "/executions"), 200).size()).isZero();
        var response = mvc.perform(post(review + "/feedback").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("X-Report-Id"))
                .andExpect(header().doesNotExist("Location")).andReturn().getResponse();
        send(get(reports() + "/" + response.getHeader(ExecutionMonitor.HEADER)), 404);
        assertThat(read(reports())).isEqualTo(empty);
        assertThat(read(events + "?type=AGENT_EXECUTION").toString()).doesNotContain("reportSource");
    }

    @Test
    void keepsTheOriginalAdviceThroughConfirmationArchivalAndScenarioReplacement() throws Exception {
        long id = interview().at("/extraction/created/0/id").asLong();
        var draft = generate();
        var original = detail(draft);
        send(post(base + "/requirements/" + id + "/confirm").content("{\"version\":1}"), 200);
        var confirmed = generate();
        assertThat(confirmed.feedback().at("/nextSteps/0/metric")).isNotEqualTo(draft.feedback().at("/nextSteps/0/metric"));
        projects.update(project, new UpdateProjectRequest("归档后的练习", Project.Status.ARCHIVED));
        jdbc.update("UPDATE project SET scenario_revision=99 WHERE id=?", project);
        assertThat(read(review + "/score").get("status").asString()).isEqualTo("UNSUPPORTED");
        var eventsBefore = read(events);
        var links = eventsBefore.get("events").valueStream().map(e -> e.at("/details/reportSource"))
                .filter(JsonNode::isString).map(JsonNode::asString).toList();
        assertThat(links).containsExactly(reports() + "/" + draft.id(), reports() + "/" + confirmed.id());
        assertThat(eventsBefore.toString()).doesNotContain("strengths", "nextSteps", "评审概述");
        assertThat(detail(draft)).isEqualTo(original);
        assertThat(read(reports() + "/latest")).isEqualTo(detail(confirmed));
        assertThat(read(events)).isEqualTo(eventsBefore);
        var page = read(reports() + "?mode=DEMO&status=PARTIAL");
        assertThat(page.get("projectId").asLong()).isEqualTo(project);
        assertThat(page.get("reports").size()).isEqualTo(2);
        var summary = page.at("/reports/1");
        assertThat(summary.get("reportId").asString()).isEqualTo(draft.id());
        assertThat(summary.get("createdAt")).isEqualTo(original.get("createdAt"));
        assertThat(summary.get("rulesVersion")).isEqualTo(draft.feedback().at("/assessment/rulesVersion"));
        assertThat(summary.get("status").asString()).isEqualTo("PARTIAL");
        assertThat(summary.get("range")).isEqualTo(draft.feedback().at("/assessment/range"));
        assertThat(summary.get("score").isNull()).isTrue();
        assertThat(page.toString()).doesNotContain("feedback", "summary", "strengths", "nextSteps", "dimensions", "预约");
        assertThat(read(reports() + "?mode=LIVE").get("reports").size()).isZero();
        assertThat(read(reports() + "?status=SCORED").get("reports").size()).isZero();
    }

    @Test
    void capturesBothPendingAndFinalMarksAndNeverReplaysChecksOrDrills() throws Exception {
        long id = confirm();
        map(id, 2);
        connect(app.url());
        var baseline = execute().get("runId").asString();
        expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        var partial = generate();
        assertThat(partial.feedback().at("/assessment/range/minimum").asDouble()).isEqualTo(80.39);
        try (var learner = SampleLearner.start("2030-06-01T07:31", port)) {
            forwardRaceAndNotification(learner);
            expectDrillResult(baseline, "booking-02", "RACE_VERIFIED");
            expectDrillResult(baseline, "booking-03", "NOTIFICATION_DELAY_VERIFIED");
        }
        int calls = app.calls();
        var scored = generate();
        assertThat(scored.feedback().at("/assessment/score").asInt()).isEqualTo(100);
        var summary = read(reports() + "?status=SCORED").at("/reports/0");
        assertThat(summary.get("score").asInt()).isEqualTo(100);
        assertThat(summary.get("range").isNull()).isTrue();
        assertThat(summary.get("reportId").asString()).isEqualTo(scored.id());
        assertThat(read(reports() + "?status=PARTIAL").at("/reports/0/reportId").asString()).isEqualTo(partial.id());
        // 破坏底层验收记录后，重算会被拒绝，已保存报告仍能独立回查。
        jdbc.update("UPDATE acceptance_run SET evidence=JSON_SET(evidence,'$.checks[0].status','FAILED') WHERE run_id=?",
                baseline);
        send(get(review + "/score"), 500);
        detail(partial);
        assertThat(detail(scored).toString()).doesNotContain("guest-", "http://", "reservationId", "最多可以提前");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void identicalReviewsRemainDistinctAndPagingDoesNotShiftWhenANewReportArrives() throws Exception {
        interview();
        var first = generate();
        var second = generate();
        var third = generate();
        assertThat(second.feedback()).isEqualTo(first.feedback());
        assertThat(second.id()).isNotEqualTo(first.id());
        jdbc.update("UPDATE project_review_report SET created_at='2026-01-01 00:00:00' WHERE project_id=?", project);
        var page = read(reports() + "?limit=2");
        assertThat(page.at("/reports/0/reportId").asString()).isEqualTo(third.id());
        assertThat(page.get("nextAfter").asString()).isEqualTo(second.id());
        var latest = generate();
        var rest = read(reports() + "?limit=2&after=" + second.id());
        assertThat(rest.get("reports").size()).isOne();
        assertThat(rest.at("/reports/0/reportId").asString()).isEqualTo(first.id());
        assertThat(rest.get("nextAfter").isNull()).isTrue();
        assertThat(read(reports() + "/latest")).isEqualTo(detail(latest));
        assertThat(read(reports() + "?after=" + first.id()).get("reports").size()).isZero();
    }

    @Test
    void rejectsAmbiguousFiltersAndConfinesDetailsAndCursorsToTheProject() throws Exception {
        interview();
        var saved = generate();
        long other = projects.create(new CreateProjectRequest("另一个项目", "study-room")).getId();
        var otherReports = "/api/v1/projects/" + other + "/review/reports";
        for (String path : List.of(otherReports + "/" + saved.id(), otherReports + "?after=" + saved.id(),
                reports() + "/" + UUID.randomUUID(), reports() + "?after=" + UUID.randomUUID())) {
            assertThat(send(get(path), 404).get("code").asString()).isEqualTo("PROJECT_REPORT_NOT_FOUND");
        }
        assertThat(read(otherReports).get("reports").size()).isZero();
        assertThat(send(get("/api/v1/projects/99999999/review/reports"), 404).get("code").asString())
                .isEqualTo("PROJECT_NOT_FOUND");
        send(get("/api/v1/projects/0/review/reports"), 400);
        for (var suffix : List.of("?limit=0", "?limit=101", "?limit=", "?mode=demo", "?mode=LIVE&mode=DEMO",
                "?status=NO_EVIDENCE", "?status=GENERATED", "?projectId=1", "?offset=1", "?after=bad", "/bad",
                "?after=0-0-0-0-0", "/1-2-3-4-5", "/ ",
                "?mode=LIVE&after=" + saved.id(), "?status=SCORED&after=" + saved.id(),
                "/latest?mode=LIVE", "/" + saved.id() + "?limit=1")) {
            assertThat(send(get(reports() + suffix), 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
        }
        assertThatThrownBy(() -> jdbc.update("UPDATE project_review_report SET project_id=? WHERE report_id=?",
                other, saved.id())).isInstanceOf(DataAccessException.class);
    }

    @Test
    void aMetricsWriteFailureDoesNotLoseAnAlreadySavedReview() throws Exception {
        interview();
        jdbc.execute("ALTER TABLE agent_execution ADD CONSTRAINT refuse_metrics CHECK (project_id <> "
                + project + " OR operation <> 'REVIEW_PROJECT')");
        try {
            var saved = generate();
            assertThat(read(reports() + "/latest")).isEqualTo(detail(saved));
            assertThat(read(reports()).at("/reports/0/reportId").asString()).isEqualTo(saved.id());
            send(get(base + "/executions/" + saved.id()), 404);
            assertThat(read(events).toString()).doesNotContain("reportSource");
        } finally {
            jdbc.execute("ALTER TABLE agent_execution DROP CONSTRAINT refuse_metrics");
        }
    }

    @Test
    void aReportIdCanOnlyBeSavedOnceAndOnlyWithAGeneratedAssessment() throws Exception {
        interview();
        var saved = generate();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO project_review_report (project_id, report_id, format_version, feedback, checksum)
                SELECT project_id, report_id, format_version, feedback, checksum
                  FROM project_review_report WHERE report_id=?
                """, saved.id())).isInstanceOf(DataAccessException.class).hasStackTraceContaining("uk_review_report_id");
        for (var field : List.of("$.status", "$.agentId", "$.provider", "$.assessment.status")) {
            assertThatThrownBy(() -> jdbc.update("""
                    UPDATE project_review_report SET feedback=JSON_SET(feedback, ?, 'SKIPPED') WHERE report_id=?
                    """, field, saved.id())).isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.update("""
                UPDATE project_review_report SET feedback=JSON_SET(feedback,'$.assessment.score',100) WHERE report_id=?
                """, saved.id())).isInstanceOf(DataAccessException.class).hasStackTraceContaining("chk_review_report_score");
        detail(saved);
    }

    @Test
    void neverReplacesDamagedOrUnsupportedReportsWithNewlyGeneratedFeedback() throws Exception {
        interview();
        var intact = generate();
        var invalid = generate();
        jdbc.update("UPDATE project_review_report SET format_version=99 WHERE report_id=?", invalid.id());
        assertThat(send(get(reports() + "/latest"), 500).get("code").asString()).isEqualTo("PROJECT_REPORT_INVALID");
        jdbc.update("""
                UPDATE project_review_report SET format_version=1,
                    feedback=JSON_SET(feedback,'$.summary','不应返回的损坏评语') WHERE report_id=?
                """, invalid.id());
        var error = send(get(reports() + "/" + invalid.id()), 500);
        assertThat(error.get("code").asString()).isEqualTo("PROJECT_REPORT_INVALID");
        assertThat(error.toString()).doesNotContain("不应返回", "feedback", "SELECT");
        detail(intact);
        assertThat(read(reports()).get("reports").size()).isEqualTo(2);
        assertThat(send(get(base + "/executions?operation=REVIEW_PROJECT"), 200).size()).isEqualTo(2);
    }
}

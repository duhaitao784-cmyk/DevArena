package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "devarena.scenarios.path=", "devarena.scenarios.default-id=study-room", "server.address=127.0.0.1"})
class ProjectReportComparisonIT extends ProjectReviewTestSupport {

    @LocalServerPort
    int port;

    private String save() throws Exception {
        var response = mvc.perform(post(review + "/feedback").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(header().exists("X-Report-Id")).andReturn().getResponse();
        return response.getHeader("X-Report-Id");
    }

    private String path() {
        return review + "/reports/compare";
    }

    private String params(String from, String to) {
        return "?fromReportId=" + from + "&toReportId=" + to;
    }

    private JsonNode compare(String from, String to) throws Exception {
        return read(path() + params(from, to));
    }

    private String document(String from, String to) throws Exception {
        var response = mvc.perform(get(path() + "/document" + params(from, to)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("X-Execution-Id")).andReturn().getResponse();
        assertThat(response.getContentType()).startsWith("text/markdown").containsIgnoringCase("UTF-8");
        assertThat(response.getHeader("Content-Disposition")).contains("attachment",
                "project-" + project + "-review-comparison.md");
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void followsProgressFromDraftToConfirmationAndMappingUsingOnlyTheSelectedSnapshots() throws Exception {
        long requirement = interview().at("/extraction/created/0/id").asLong();
        var draft = save();
        send(post(base + "/requirements/" + requirement + "/confirm").content("{\"version\":1}"), 200);
        var confirmed = save();
        var result = compare(draft, confirmed);
        assertThat(result.get("basis").asString()).isEqualTo("PARTIAL_RANGES");
        assertThat(result.get("scoreDelta").isNull()).isTrue();
        assertThat(result.get("minimumDelta").asDouble()).isEqualTo(23.53);
        assertThat(result.get("maximumDelta").asInt()).isZero();
        assertThat(result.at("/delta/earned").asInt()).isEqualTo(20);
        assertThat(result.at("/delta/pending").asInt()).isEqualTo(-20);
        assertThat(result.at("/progress/improved").valueStream().map(JsonNode::asString).toList())
                .containsExactly("REQUIREMENT_REVIEW", "SOURCE_TRACE");
        assertThat(result.at("/progress/pending").valueStream().map(JsonNode::asString).toList())
                .containsExactly("ACCEPTANCE_CHECKS", "REQUIREMENT_VERIFICATION", "INCIDENT_RESULTS");
        assertThat(result.at("/progress/failed").size()).isZero();
        assertThat(result.get("dimensions").size()).isEqualTo(4);
        assertThat(result.at("/dimensions/0/delta/earned").asInt()).isEqualTo(20);
        assertThat(result.at("/dimensions/0/items/1/before/counts/pending").asInt()).isOne();
        assertThat(result.at("/dimensions/0/items/1/after/counts/met").asInt()).isOne();
        assertThat(result.at("/nextSteps/0/metric").asString()).isEqualTo("REQUIREMENT_VERIFICATION");
        assertThat(read(result.at("/from/source").asString()).get("reportId").asString()).isEqualTo(draft);
        assertThat(read(result.at("/to/source").asString()).at("/feedback/nextSteps")).isEqualTo(result.get("nextSteps"));
        var original = document(draft, confirmed);
        assertThat(original).contains("下限从 5.88 变为 29.41", "需求分析", "已确认需求的原始出处",
                "有进步", "后一份仍待评", "+20", "如何验证", draft, confirmed).doesNotContain("最多可以提前", "null", "NaN");

        map(requirement, 2);
        var mapped = save();
        var linkOnly = compare(confirmed, mapped);
        assertThat(linkOnly.at("/progress/improved").size()).isZero();
        assertThat(linkOnly.at("/dimensions/2/items/1/change").asString()).isEqualTo("EVIDENCE_CHANGED");
        assertThat(linkOnly.at("/dimensions/2/items/1/after/detail").asString()).contains("未验证 1 条");
        assertThat(linkOnly.at("/notes/0").asString()).contains("已关联用例的需求从 0 条增加到 1 条", "1 条未验证");
        assertThat(linkOnly.at("/nextSteps/0/metric").asString()).isEqualTo("ACCEPTANCE_CHECKS");
        projects.update(project, new UpdateProjectRequest("另一个名字", Project.Status.ARCHIVED));
        jdbc.update("UPDATE project SET scenario_revision=99 WHERE id=?", project);
        assertThat(read(review + "/score").get("status").asString()).isEqualTo("UNSUPPORTED");
        var previousEvents = read(events);
        var previousReports = read(review + "/reports");
        assertThat(compare(draft, confirmed)).isEqualTo(result);
        assertThat(document(draft, confirmed)).isEqualTo(original);
        assertThat(read(review + "/reports")).isEqualTo(previousReports);
        assertThat(read(events)).isEqualTo(previousEvents);
    }

    @Test
    void newChangeRequestChangesTheDenominatorAndDoesNotImplyRegression() throws Exception {
        long requirement = confirm();
        var first = save();
        var request = propose(requirement);
        var second = save();
        var result = compare(first, second);
        assertThat(result.get("basis").asString()).isEqualTo("SCOPE_CHANGED");
        assertThat(result.at("/from/points/applicable").asInt()).isEqualTo(85);
        assertThat(result.at("/to/points/applicable").asInt()).isEqualTo(100);
        assertThat(result.at("/delta/applicable").asInt()).isEqualTo(15);
        assertThat(result.at("/delta/earned").asInt()).isZero();
        assertThat(result.at("/progress/regressed").size()).isZero();
        assertThat(result.at("/dimensions/1/items/0/change").asString()).isEqualTo("SCOPE_CHANGED");
        assertThat(result.at("/nextSteps/0/metric").asString()).isEqualTo("CHANGE_RESOLUTION");
        for (var key : List.of("scoreDelta", "minimumDelta", "maximumDelta")) {
            assertThat(result.get(key).isNull()).isTrue();
        }
        assertThat(document(first, second)).contains("85 分变为 100 分", "不适用", "待审").doesNotContain("需调整日期提示");
        send(post(base + "/change-requests/" + request + "/approve").content("{\"version\":2}"), 200);
        var approved = compare(second, save());
        assertThat(approved.at("/progress/improved/0").asString()).isEqualTo("CHANGE_RESOLUTION");
        assertThat(approved.at("/delta/earned").asInt()).isEqualTo(15);
    }

    @Test
    void aFailedRetestThenARepairChangeTheFinalGradeWhileANewBaselineOnlyDefersDrills() throws Exception {
        long id = confirm();
        map(id, 2);
        connect(app.url());
        var baseline = execute().get("runId").asString();
        expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        var partial = save();
        try (var learner = SampleLearner.start("2030-06-01T07:31", port)) {
            forwardRaceAndNotification(learner);
            expectDrillResult(baseline, "booking-02", "RACE_VERIFIED");
            expectDrillResult(baseline, "booking-03", "NOTIFICATION_DELAY_VERIFIED");
        }
        var full = save();
        app.handle(exchange -> {
            var reply = forward(exchange);
            if (exchange.getRequestURI().getPath().endsWith("/reservations")) {
                reply = new Reply(201, reply.body());
            }
            reply.send(exchange);
        });
        var failedRun = expectDrillResult(baseline, "booking-01", "DUPLICATE_CREATION");
        var failed = save();
        app.handle(exchange -> forward(exchange).send(exchange));
        var fixedRun = expectDrillResult(baseline, "booking-01", "RETRY_VERIFIED");
        var fixed = save();
        var newBaseline = execute().get("runId").asString();
        var latest = save();
        int calls = app.calls();
        var ready = compare(partial, full);
        assertThat(ready.get("basis").asString()).isEqualTo("NOW_SCORED");
        assertThat(ready.get("scoreDelta").isNull()).isTrue();
        assertThat(ready.at("/to/score").asInt()).isEqualTo(100);
        var down = compare(full, failed);
        assertThat(down.get("basis").asString()).isEqualTo("FINAL_SCORES");
        assertThat(down.get("scoreDelta").asDouble()).isEqualTo(-9.80);
        assertThat(down.get("minimumDelta").isNull()).isTrue();
        assertThat(down.at("/progress/regressed/0").asString()).isEqualTo("INCIDENT_RESULTS");
        assertThat(down.at("/progress/failed/0").asString()).isEqualTo("INCIDENT_RESULTS");
        assertThat(down.at("/dimensions/3/delta/lost").asDouble()).isEqualTo(8.33);
        var up = compare(failed, fixed);
        assertThat(up.get("scoreDelta").asDouble()).isEqualTo(9.80);
        assertThat(up.at("/progress/improved/0").asString()).isEqualTo("INCIDENT_RESULTS");
        assertThat(up.at("/progress/failed").size()).isZero();
        assertThat(up.at("/progress/pending").size()).isZero();
        assertThat(up.at("/dimensions/3/items/0/before/source").asString()).endsWith(failedRun);
        assertThat(up.at("/dimensions/3/items/0/after/source").asString()).endsWith(fixedRun);
        assertThat(document(failed, fixed)).contains("90.20", "100.00", "增加 9.80 分", "+8.33")
                .doesNotContain("guest-", "http://", "reservationId", "receiptId", "后一份有明确失分", "后一份仍待评");
        var reset = compare(fixed, latest);
        assertThat(reset.get("basis").asString()).isEqualTo("NOW_PARTIAL");
        assertThat(reset.get("scoreDelta").isNull()).isTrue();
        assertThat(reset.at("/progress/regressed").size()).isZero();
        assertThat(reset.at("/dimensions/3/items/0/change").asString()).isEqualTo("MORE_PENDING");
        assertThat(reset.at("/notes/0").asString()).contains("演练基线");
        assertThat(reset.at("/from/verification/incidents/acceptanceRunId").asString()).isEqualTo(baseline);
        assertThat(reset.at("/to/verification/incidents/acceptanceRunId").asString()).isEqualTo(newBaseline);
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void validatesBothPathsAndUsesInsertionOrderWithinTheProjectEvenForSameMillisecond() throws Exception {
        interview();
        var first = save();
        var last = save();
        jdbc.update("UPDATE project_review_report SET created_at='2026-01-01 00:00:00' WHERE project_id=?", project);
        assertThat(compare(first, last).get("minimumDelta").asInt()).isZero();
        var other = projects.create(new CreateProjectRequest("另外的项目", "study-room")).getId();
        var missing = UUID.randomUUID().toString();
        for (String path : List.of(path(), path() + "/document")) {
            for (String query : List.of("", "?fromReportId=" + first, "?toReportId=" + last, params("", last),
                    params(first, "1-2-3-4-5"), params(first, first), params(last, first),
                    params(first, last) + "&fromReportId=" + first, params(first, last) + "&toReportId=" + missing,
                    params(first, last) + "&limit=2", "?from=" + first + "&to=" + last)) {
                assertThat(send(get(path + query), 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
            }
            for (var uri : List.of(path + params(first, missing), path + params(missing, last),
                    path.replace(base, "/api/v1/projects/" + other) + params(first, last))) {
                var error = send(get(uri), 404);
                assertThat(error.get("code").asString()).isEqualTo("PROJECT_REPORT_NOT_FOUND");
                assertThat(error.toString()).doesNotContain("评语", first, last);
            }
            assertThat(send(get(path.replace(base, "/api/v1/projects/99999999") + params(first, last)), 404)
                    .get("code").asString()).isEqualTo("PROJECT_NOT_FOUND");
        }
    }

    @Test
    void refusesDamagedAndIncompatibleReportsWithoutRegradingOrFallingBackToLatest() throws Exception {
        interview();
        var first = save();
        var last = save();
        save();
        jdbc.update("UPDATE project_review_report SET feedback=JSON_SET(feedback, '$.summary','错误内容') WHERE report_id=?",
                last);
        for (var suffix : List.of("", "/document")) {
            var failure = send(get(path() + suffix + params(first, last)), 500);
            assertThat(failure.get("code").asString()).isEqualTo("PROJECT_REPORT_INVALID");
            assertThat(failure.toString()).doesNotContain("错误内容", "INSERT", "feedback");
        }
        // 模拟曾在其他版本下保存的有效报告。两份都采用相同旧规则时，仍应按原快照比较。
        for (var id : List.of(last, first)) {
            jdbc.update("""
                    UPDATE project_review_report SET feedback=JSON_SET(feedback, '$.assessment.rulesVersion','0.9.0'),
                        checksum=UNHEX(SHA2(CONCAT(report_id,feedback),256)) WHERE report_id=?
                    """, id);
            if (id.equals(last)) {
                for (var suffix : List.of("", "/document")) {
                    assertThat(send(get(path() + suffix + params(first, last)), 409).get("code").asString())
                            .isEqualTo("PROJECT_REPORTS_INCOMPATIBLE");
                }
            }
        }
        assertThat(compare(first, last).get("rulesVersion").asString()).isEqualTo("0.9.0");
        assertThat(read(review + "/reports").get("reports").size()).isEqualTo(3);
    }
}

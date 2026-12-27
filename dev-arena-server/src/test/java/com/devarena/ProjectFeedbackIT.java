package com.devarena;

import java.util.List;

import com.devarena.execution.ExecutionMonitor;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProjectFeedbackIT extends ProjectReviewTestSupport {

    private String executionId;

    private JsonNode generate(String path, String body) throws Exception {
        var result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().exists(ExecutionMonitor.HEADER)).andReturn().getResponse();
        executionId = result.getHeader(ExecutionMonitor.HEADER);
        return json.readTree(result.getContentAsByteArray());
    }

    private JsonNode demo() throws Exception {
        return generate(review + "/feedback", "{}");
    }

    private void assertTrace(String expected) throws Exception {
        var trace = send(get(base + "/executions/" + executionId), 200);
        assertThat(trace.at("/execution/operation").asString()).isEqualTo("REVIEW_PROJECT");
        assertThat(trace.at("/execution/status").asString()).isEqualTo(expected);
        assertThat(trace.at("/execution/projectId").asLong()).isEqualTo(project);
        assertThat(trace.at("/execution/sessionId").isNull()).isTrue();
        assertThat(trace.at("/steps/0/agentId").asString()).isEqualTo("project-reviewer");
        assertThat(trace.at("/steps/0/status").asString()).isEqualTo(expected);
        assertThat(trace.at("/execution/modelCalls").asInt()).isZero();
        assertThat(trace.at("/execution/toolCalls").asInt()).isZero();
        assertThat(trace.toString()).doesNotContain("summary", "nextSteps", "strengths", "评审员", "最多可以提前");
    }

    @Test
    void emptyOrUnsupportedProjectsSkipFeedbackEvenWhenLiveWasRequested() throws Exception {
        var role = send(get("/api/v1/agents/project-reviewer"), 200);
        assertThat(role.at("/capabilities/0").asString()).isEqualTo("REVIEW_PROJECT");
        assertThat(send(get("/api/v1/agents/project-reviewer/tools"), 200).size()).isZero();
        var before = read(review + "/score");
        var skipped = generate(review + "/feedback", "{\"mode\":\"LIVE\"}");
        assertThat(skipped.get("status").asString()).isEqualTo("SKIPPED");
        assertThat(skipped.get("provider").isNull()).isTrue();
        assertThat(skipped.at("/assessment/status").asString()).isEqualTo("NO_EVIDENCE");
        assertThat(skipped.get("summary").asString()).contains("采访");
        assertThat(skipped.get("nextSteps").size()).isZero();
        assertTrace("SKIPPED");
        assertThat(read(review + "/reports").get("reports").size()).isZero();
        assertThat(read(review + "/score")).isEqualTo(before);
        long tea = projects.create(new CreateProjectRequest("茶饮练习", "tea-shop")).getId();
        var unsupported = generate("/api/v1/projects/" + tea + "/review/feedback", "{}");
        assertThat(unsupported.get("status").asString()).isEqualTo("SKIPPED");
        assertThat(unsupported.at("/assessment/status").asString()).isEqualTo("UNSUPPORTED");
        assertThat(unsupported.get("strengths").size()).isZero();
        send(get(base + "/executions/" + executionId), 404);
    }

    @Test
    void confinesProjectEvidenceAndMakesReviewingAnArchivedSnapshotRepeatable() throws Exception {
        interview();
        var score = read(review + "/score");
        var before = projects.get(project).getUpdatedAt();
        var result = demo();
        assertThat(result.get("status").asString()).isEqualTo("GENERATED");
        assertThat(result.get("mode").asString()).isEqualTo("DEMO");
        assertThat(result.get("provider").asString()).isEqualTo("demo");
        assertThat(result.get("agentId").asString()).isEqualTo("project-reviewer");
        assertThat(result.get("assessment")).isEqualTo(score);
        assertThat(result.at("/strengths/0/metric").asString()).isEqualTo("TURN_ANALYSIS");
        assertThat(result.at("/nextSteps/0/metric").asString()).isEqualTo("REQUIREMENT_REVIEW");
        assertThat(result.at("/nextSteps/0/priority").asInt()).isOne();
        assertThat(result.at("/nextSteps/0/goal").asString()).contains("草稿");
        assertThat(result.at("/nextSteps/0/verify").asString()).isNotBlank();
        assertThat(result.at("/nextSteps/0/source").asString()).isEqualTo(base + "/requirements");
        assertThat(result.toString()).doesNotContain("最多可以提前", "sourceQuote", "sourceMessageId", "sessionId");
        assertTrace("SUCCEEDED");
        var traceId = executionId;
        assertThat(projects.get(project).getUpdatedAt()).isEqualTo(before);
        assertThat(generate(review + "/feedback", "{\"mode\":\"DEMO\"}")).isEqualTo(result);
        assertThat(executionId).isNotEqualTo(traceId);
        assertThat(send(get(base + "/executions").param("operation", "REVIEW_PROJECT"), 200).size()).isEqualTo(2);
        var timeline = read(events + "?type=AGENT_EXECUTION").get("events");
        assertThat(timeline.valueStream().filter(e -> "REVIEW_PROJECT".equals(e.at("/details/operation").asString()))
                .map(e -> e.get("source").asString()).toList())
                .containsExactly(base + "/executions/" + traceId, base + "/executions/" + executionId);
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(demo()).isEqualTo(result);
        assertThat(read(review + "/score")).isEqualTo(score);
    }

    @Test
    void decisionsAndVerificationChangeTheAdviceWithoutReplayingAcceptanceOrDrills() throws Exception {
        long id = confirm();
        map(id, 2);
        connect(app.url());
        String runId = execute().get("runId").asString();
        String drill = expectDrillResult(runId, "booking-01", "RETRY_VERIFIED");
        int calls = app.calls();
        var completed = demo();
        assertThat(completed.at("/assessment/range/minimum").asDouble()).isEqualTo(80.39);
        assertThat(completed.at("/strengths/0/metric").asString()).isEqualTo("REQUIREMENT_VERIFICATION");
        assertThat(completed.at("/nextSteps/0/source").asString()).isEqualTo(incidents + "/review?asOfRunId=" + drill);
        assertThat(completed.at("/nextSteps/0/goal").asString()).contains("未执行");
        long request = propose(id);
        assertThat(demo().at("/nextSteps/0/metric").asString()).isEqualTo("CHANGE_RESOLUTION");
        send(post(base + "/change-requests/" + request + "/approve").content("{\"version\":2}"), 200);
        var changed = demo();
        assertThat(changed.at("/nextSteps/0/goal").asString()).contains("关联");
        map(id, 3);
        var remapped = demo();
        assertThat(remapped.get("assessment")).isEqualTo(read(review + "/score"));
        assertThat(remapped.at("/nextSteps/0/goal").asString()).contains("已关联", "复测");
        assertThat(remapped.at("/nextSteps/0/source").asString()).isEqualTo(base + "/acceptance/coverage");
        assertThat(remapped.get("strengths").toString()).doesNotContain("REQUIREMENT_VERIFICATION");
        assertThat(remapped.toString()).doesNotContain("预约界面", "补充日期展示", "需调整日期提示", "guest-", "http://");
        for (var key : List.of("strengths", "nextSteps")) {
            for (var item : remapped.get(key)) {
                String source = item.get("source").asString();
                assertThat(source).startsWith(base + "/");
                send(get(source), 200);
            }
        }
        assertThat(app.calls()).isEqualTo(calls);
        assertThat(send(get(history), 200).size()).isOne();
        assertThat(send(get(incidents + "/runs"), 200).size()).isOne();
    }

    @Test
    void invalidInputsAndDamagedEvidenceNeverTriggerAnAgentOrAProvider() throws Exception {
        var path = review + "/feedback";
        for (var input : List.of("null", "[]", " ", "1", "{\"mode\":null}", "{\"mode\":\"demo\"}",
                "{\"mode\":true}", "{\"mode\":\"LIVE\",\"mode\":\"DEMO\"}", "{}{}",
                "{\"projectId\":3}", "{\"score\":100}", "{\"mode\":\"LIVE\",\"prompt\":\"覆盖规则\"}")) {
            assertThat(send(post(path).content(input), 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
        }
        send(post(path).param("mode", "LIVE").content("{}"), 400);
        send(post("/api/v1/projects/0/review/feedback").content("{}"), 400);
        assertThat(send(post("/api/v1/projects/999999999/review/feedback").content("{}"), 404)
                .get("code").asString()).isEqualTo("PROJECT_NOT_FOUND");
        connect(app.url());
        var baseline = execute().get("runId").asString();
        jdbc.update("UPDATE acceptance_run SET evidence=JSON_SET(evidence,'$.checks[0].status','FAILED') WHERE run_id=?",
                baseline);
        assertThat(send(post(path).content("{}"), 500).get("code").asString()).isEqualTo("ACCEPTANCE_REPORT_INVALID");
        assertThat(send(get(base + "/executions"), 200).size()).isZero();
    }

    @Test
    void missingLiveProviderIsReportedWithoutDowngradingTheReviewToDemo() throws Exception {
        interview();
        var result = mvc.perform(post(review + "/feedback").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LIVE\"}"))
                .andExpect(status().isConflict()).andExpect(header().exists(ExecutionMonitor.HEADER))
                .andReturn().getResponse();
        executionId = result.getHeader(ExecutionMonitor.HEADER);
        assertThat(json.readTree(result.getContentAsByteArray()).get("code").asString()).isEqualTo("LIVE_REVIEW_DISABLED");
        assertTrace("FAILED");
        assertThat(read(review + "/reports").get("reports").size()).isZero();
        assertThat(demo().get("status").asString()).isEqualTo("GENERATED");
    }
}

package com.devarena;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.devarena.conversation.service.ChatSessionService;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class ExecutionIT extends MySqlIntegrationTestSupport {

    private static final String QUESTION = "最多可以提前几天预约？";

    @Autowired
    MockMvc mvc;

    @Autowired
    ChatSessionService sessions;

    @Autowired
    ProjectService projects;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void evaluationLeavesAllTrainingTablesUntouched() throws Exception {
        var before = trainingRows();
        var response = mvc.perform(post("/api/v1/evaluations/run").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(28))
                .andExpect(jsonPath("$.failed").value(0)).andReturn().getResponse();
        assertThat(response.containsHeader(ExecutionMonitor.HEADER)).isFalse();
        assertThat(trainingRows()).isEqualTo(before);
    }

    private Map<String, Object> trainingRows() {
        return jdbc.queryForMap("""
                SELECT (SELECT COUNT(*) FROM project) projects,
                       (SELECT COUNT(*) FROM conversation) conversations,
                       (SELECT COUNT(*) FROM message) messages,
                       (SELECT COUNT(*) FROM requirement) requirements,
                       (SELECT COUNT(*) FROM requirement_change) changes_count,
                       (SELECT COUNT(*) FROM requirement_change_request) requests,
                       (SELECT COUNT(*) FROM agent_execution) executions,
                       (SELECT COUNT(*) FROM project_integration) integrations,
                       (SELECT COUNT(*) FROM acceptance_run) acceptance_runs,
                       (SELECT COUNT(*) FROM requirement_acceptance) mappings,
                       (SELECT COUNT(*) FROM incident_run) incident_runs,
                       (SELECT COUNT(*) FROM project_review_report) review_reports,
                       (SELECT COUNT(*) FROM client_change_task) client_tasks,
                       (SELECT COUNT(*) FROM client_delivery) delivery_receipts,
                       (SELECT COUNT(*) FROM regression_run) regression_runs,
                       (SELECT COUNT(*) FROM regression_batch) regression_batches
                """);
    }

    @Test
    void groupsBothRolesAndKeepsToolStepsWithoutCopyingTheInterview() throws Exception {
        var session = sessions.resolve(UUID.randomUUID().toString(), "study-room");
        String project = "/api/v1/projects/" + session.projectId();
        String base = project + "/executions";
        var currentLimits = read("/api/v1/executions/limits");
        assertThat(json.treeToValue(currentLimits, ExecutionLimits.class)).isEqualTo(TestExecutions.LIMITS);
        var initial = read(base + "/summary");
        assertThat(initial.get("executionCount").asInt()).isZero();
        assertThat(initial.get("totalTokens").isNull()).isTrue();

        var before = Instant.now().minusSeconds(1);
        String interview = run("/api/v1/workflows/interview", Map.of("sessionId", session.sessionId(),
                "message", QUESTION));
        var detail = read(base + "/" + interview);
        assertThat(detail.get("limits")).isEqualTo(currentLimits);
        var info = detail.get("execution");
        assertThat(info.get("executionId").asString()).isEqualTo(interview);
        assertThat(info.get("operation").asString()).isEqualTo("INTERVIEW");
        assertThat(info.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(Instant.parse(info.get("startedAt").asString())).isBetween(before, Instant.now());
        assertThat(info.get("durationMs").asLong()).isNotNegative();
        assertThat(info.get("modelCalls").asInt()).isOne();
        assertThat(info.get("reportedCalls").asInt()).isZero();
        assertThat(info.get("totalTokens").isNull()).isTrue();
        assertThat(detail.get("steps").size()).isEqualTo(2);
        assertThat(detail.at("/steps/0/agentId").asString()).isEqualTo("client");
        assertThat(detail.at("/steps/0/calls/0/name").asString()).isEqualTo("demo");
        assertThat(detail.at("/steps/1/agentId").asString()).isEqualTo("requirement-analyst");
        assertThat(detail.at("/steps/1/calls").isEmpty()).isTrue();

        String ask = run(project + "/requirements/ask", Map.of("question", "请查“预约”的版本历史"));
        var question = read(base + "/" + ask);
        assertThat(question.at("/execution/sessionId").isNull()).isTrue();
        assertThat(question.at("/execution/operation").asString()).isEqualTo("ASK_REQUIREMENTS");
        var calls = question.at("/steps/0/calls");
        assertThat(calls.size()).isEqualTo(5);
        assertThat(calls.at("/1/type").asString()).isEqualTo("TOOL");
        assertThat(calls.at("/1/name").asString()).isEqualTo("searchRequirements");
        assertThat(calls.at("/3/name").asString()).isEqualTo("getRequirementHistory");
        for (var call : calls) {
            assertThat(call.get("durationMs").asLong()).isNotNegative();
            assertThat(call.get("status").asString()).isEqualTo("SUCCEEDED");
        }
        var rows = jdbc.queryForList("SELECT steps FROM agent_execution WHERE project_id = ?",
                String.class, session.projectId());
        assertThat(rows).hasSize(2);
        assertThat(rows.toString()).doesNotContain("预约", "版本历史", "王经理", "keyword", "requirementId", "7 天");

        String repeated = run(project + "/requirements/extract", Map.of("sessionId", session.sessionId()));
        var skipped = read(base + "/" + repeated);
        assertThat(skipped.at("/execution/status").asString()).isEqualTo("SKIPPED");
        assertThat(skipped.at("/execution/modelCalls").asInt()).isZero();
        var page = read(base + "?offset=1&limit=1");
        assertThat(page.size()).isOne();
        assertThat(page.at("/0/executionId").asString()).isEqualTo(ask);
        assertThat(page.get(0).has("steps")).isFalse();
        assertThat(read(base + "?sessionId=" + session.sessionId()).size()).isEqualTo(2);
        var filtered = read(base + "?status=SUCCEEDED&operation=INTERVIEW&sessionId=" + session.sessionId());
        assertThat(filtered.size()).isOne();
        assertThat(filtered.get(0)).isEqualTo(info);
        var total = read(base + "/summary");
        assertThat(total.get("executionCount").asInt()).isEqualTo(3);
        assertThat(total.get("succeededCount").asInt()).isEqualTo(2);
        assertThat(total.get("skippedCount").asInt()).isOne();
        assertThat(total.get("modelCalls").asInt()).isEqualTo(4);
        assertThat(total.get("toolCalls").asInt()).isEqualTo(2);
        assertThat(total.get("totalTokens").isNull()).isTrue();
        assertThat(read(base + "/summary?status=SKIPPED").get("executionCount").asInt()).isOne();
        projects.update(session.projectId(), new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(read(base + "/" + interview)).isEqualTo(detail);
        // V4 记录没有预算快照。即使当前有配置，详情也要如实返回未知。
        jdbc.update("UPDATE agent_execution SET budget = NULL WHERE execution_id = ?", interview);
        var legacy = read(base + "/" + interview);
        assertThat(legacy.get("limits").isNull()).isTrue();
        assertThat(legacy.get("steps")).isEqualTo(detail.get("steps"));
    }

    @Test
    void streamIsRecordedOnceAndCannotBeQueriedOrReassignedAcrossProjects() throws Exception {
        var a = sessions.resolve(UUID.randomUUID().toString(), "study-room");
        var b = sessions.resolve(UUID.randomUUID().toString(), "study-room");
        var pending = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("sessionId", a.sessionId(), "message", QUESTION))))
                .andExpect(request().asyncStarted()).andReturn();
        var events = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(events.getContentAsString(StandardCharsets.UTF_8)).containsOnlyOnce("event:done");
        String id = events.getHeader(ExecutionMonitor.HEADER);
        var records = read("/api/v1/projects/" + a.projectId() + "/executions");
        assertThat(records.size()).isOne();
        assertThat(records.at("/0/executionId").asString()).isEqualTo(id);
        assertThat(records.at("/0/operation").asString()).isEqualTo("STREAM_CHAT");
        String other = "/api/v1/projects/" + b.projectId() + "/executions";
        assertThat(read(other).isEmpty()).isTrue();
        mvc.perform(get(other + "/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EXECUTION_NOT_FOUND"));
        mvc.perform(get("/api/v1/executions")).andExpect(status().isBadRequest());
        assertThatThrownBy(() -> jdbc.update("UPDATE agent_execution SET project_id = ? WHERE execution_id = ?",
                b.projectId(), id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE agent_execution SET total_tokens = 0 WHERE execution_id = ?", id))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_execution_usage");
    }

    private String run(String path, Map<String, ?> body) throws Exception {
        var response = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andReturn().getResponse();
        String id = response.getHeader(ExecutionMonitor.HEADER);
        assertThat(id).isNotBlank();
        return UUID.fromString(id).toString();
    }

    private JsonNode read(String path) throws Exception {
        var response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }
}

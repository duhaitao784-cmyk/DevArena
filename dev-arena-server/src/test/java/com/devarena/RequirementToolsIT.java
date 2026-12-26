package com.devarena;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class RequirementToolsIT extends MySqlIntegrationTestSupport {

    private static final String PROJECTS = "/api/v1/projects/";
    private static final String AGENTS = "/api/v1/agents/";
    private static final String WORKFLOW = "/api/v1/workflows/interview";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void toolsAreDiscoverableOnlyForTheAnalyst() throws Exception {
        var result = read(AGENTS + "requirement-analyst/tools");
        assertThat(result.size()).isEqualTo(3);
        assertThat(result.at("/0/name").asString()).isEqualTo("getRequirementHistory");
        assertThat(result.at("/1/name").asString()).isEqualTo("listConfirmedRequirements");
        assertThat(result.at("/2/name").asString()).isEqualTo("searchRequirements");
        for (var tool : result) {
            assertThat(tool.propertyNames()).containsExactlyInAnyOrder("name", "description");
        }
        assertThat(read(AGENTS + "client/tools").size()).isZero();
        assertThat(read(AGENTS + "requirement-analyst").at("/capabilities/1").asString())
                .isEqualTo("ASK_REQUIREMENTS");
        mvc.perform(get(AGENTS + "unknown/tools")).andExpect(status().isNotFound());
    }

    @Test
    void searchThenHistoryUsesRealSourcesAndNeverWritesToTheProject() throws Exception {
        var interview = interview("顾客需要提前多久取消预约？");
        long project = interview.at("/chat/projectId").asLong();
        long id = interview.at("/extraction/created/0/id").asLong();
        String item = PROJECTS + project + "/requirements/" + id;
        String session = interview.at("/chat/sessionId").asString();
        assertThat(ask(project, "有哪些已确认需求？").get("sources").size()).isZero();
        send(patch(item), Map.of("version", 1, "title", "取消预约的偏好", "reason", "审核备注不外发"), 200);
        send(post(item + "/confirm"), Map.of("version", 2), 200);
        var before = state(project, item, session);

        var effective = ask(project, "当前生效的需求有哪些？");
        assertThat(effective.get("projectId").asLong()).isEqualTo(project);
        assertThat(effective.at("/toolCalls/0/name").asString()).isEqualTo("listConfirmedRequirements");
        assertThat(effective.at("/sources/0/id").asLong()).isEqualTo(id);
        assertThat(effective.at("/sources/0/status").asString()).isEqualTo("CONFIRMED");
        assertThat(effective.at("/sources/0/currentVersion").asBoolean()).isTrue();

        var history = ask(project, "请查“取消”的版本历史");
        assertThat(history.at("/toolCalls/0/name").asString()).isEqualTo("searchRequirements");
        assertThat(history.at("/toolCalls/1/name").asString()).isEqualTo("getRequirementHistory");
        assertThat(history.at("/toolCalls/1/resultCount").asInt()).isEqualTo(3);
        assertThat(history.get("sources").size()).isEqualTo(3);
        assertThat(history.at("/sources/0/version").asInt()).isEqualTo(3);
        assertThat(history.at("/sources/1/status").asString()).isEqualTo("DRAFT");
        assertThat(history.at("/sources/2/currentVersion").asBoolean()).isFalse();
        assertThat(history.at("/sources/2/version").asInt()).isOne();
        assertThat(history.get("answer").asString()).contains("本地演示", "30 分钟", "已确认", "历史");
        assertThat(history.toString()).doesNotContain(session, "sourceMessageId", "sourceQuote", "审核备注不外发");
        assertThat(state(project, item, session)).isEqualTo(before);

        send(patch(PROJECTS + project), Map.of("status", "ARCHIVED"), 200);
        assertThat(ask(project, "需求 " + id + " 的历史").get("sources")).isEqualTo(history.get("sources"));
    }

    @Test
    void independentProjectsCannotReadEachOthersHistoryOrShareToolResults() throws Exception {
        var first = interview("最多可以提前几天预约？");
        var second = interview("顾客需要提前多久取消预约？");
        long a = first.at("/chat/projectId").asLong();
        long b = second.at("/chat/projectId").asLong();
        long id = first.at("/extraction/created/0/id").asLong();
        var foreign = ask(b, "需求 " + id + " 的历史版本");
        assertThat(foreign.at("/toolCalls/0/resultCount").asInt()).isZero();
        assertThat(foreign.get("sources").size()).isZero();
        assertThat(foreign.get("answer").asString()).contains("未找到").doesNotContain("7 天");

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = executor.submit(() -> ask(a, "查看所有需求"));
            var right = executor.submit(() -> ask(b, "查看所有需求"));
            assertThat(left.get(10, TimeUnit.SECONDS).get("answer").asString()).contains("7 天").doesNotContain("30 分钟");
            assertThat(right.get(10, TimeUnit.SECONDS).get("answer").asString()).contains("30 分钟").doesNotContain("7 天");
        }
    }

    @Test
    void reopenedRequirementIsExcludedFromCurrentAgreementsAndSearchTreatsWildcardsLiterally() throws Exception {
        var interview = interview("最多可以提前几天预约？");
        long project = interview.at("/chat/projectId").asLong();
        long id = interview.at("/extraction/created/0/id").asLong();
        String item = PROJECTS + project + "/requirements/" + id;
        send(post(item + "/confirm"), Map.of("version", 1), 200);
        send(post(item + "/reopen"), Map.of("version", 2, "reason", "重新核实"), 200);
        assertThat(ask(project, "查看已确认需求").get("sources").size()).isZero();
        assertThat(ask(project, "哪些规则已经确认？").get("sources").size()).isZero();
        assertThat(ask(project, "查询“%”").get("sources").size()).isZero();
        assertThat(ask(project, "查询“_”").get("sources").size()).isZero();
        assertThat(ask(project, "查询“预约”").at("/sources/0/status").asString()).isEqualTo("DRAFT");
    }

    @Test
    void historicalSnapshotsCanHaveAnUnclassifiedKind() throws Exception {
        long project = send(post("/api/v1/projects"), Map.of("scenarioId", "study-room", "name", "早期项目"),
                201).get("id").asLong();
        jdbc.update("INSERT INTO requirement(project_id, title, description) VALUES (?, '手工录入', '提前 7 天预约')",
                project);
        long id = jdbc.queryForObject("SELECT id FROM requirement WHERE project_id = ?", Long.class, project);
        jdbc.update("""
                INSERT INTO requirement_change(requirement_id, version, change_type, snapshot)
                SELECT id, version, 'CREATED', JSON_OBJECT('kind', kind, 'status', status, 'title', title,
                       'description', description) FROM requirement WHERE id = ?
                """, id);
        assertThat(ask(project, "查询需求").at("/sources/0/description").asString()).contains("7 天");
        var result = ask(project, "需求 " + id + " 的历史");
        assertThat(result.at("/sources/0/id").asLong()).isEqualTo(id);
        assertThat(result.at("/sources/0/kind").isNull()).isTrue();
    }

    @Test
    void asksForMoreSpecificResultsWhenHistoryHasManyPages() throws Exception {
        var interview = interview("最多可以提前几天预约？");
        long project = interview.at("/chat/projectId").asLong();
        long id = interview.at("/extraction/created/0/id").asLong();
        for (int version = 1; version < 7; version++) {
            send(patch(PROJECTS + project + "/requirements/" + id),
                    Map.of("version", version, "title", "预约日期调整 " + version), 200);
        }
        var result = ask(project, "需求 " + id + " 的版本历史");
        assertThat(result.at("/toolCalls/0/hasMore").asBoolean()).isTrue();
        assertThat(result.get("sources").size()).isEqualTo(5);
        assertThat(result.at("/sources/0/version").asInt()).isEqualTo(7);
        assertThat(result.at("/sources/4/version").asInt()).isEqualTo(3);
        assertThat(result.get("answer").asString()).contains("前 5 条");
    }

    @Test
    void rejectsInvalidRequestsAndMissingProjects() throws Exception {
        String path = PROJECTS + Long.MAX_VALUE + "/requirements/ask";
        for (var bad : List.of(Map.of(), Map.of("question", " "), Map.of("question", "字".repeat(1001)),
                Map.of("question", "查需求", "projectId", 1), Map.of("question", "查需求", "agent", "client"),
                Map.of("question", "查需求", "tool", "getRequirementHistory"))) {
            assertThat(send(post(path), bad, 400).get("code").asString()).isEqualTo("INVALID_REQUEST");
        }
        assertThat(send(post(path), Map.of("question", "查需求"), 404).get("code").asString())
                .isEqualTo("PROJECT_NOT_FOUND");
        send(post(PROJECTS + "0/requirements/ask"), Map.of("question", "查需求"), 400);
    }

    private List<?> state(long project, String item, String session) throws Exception {
        String path = PROJECTS + project;
        return List.of(read(path), read(path + "/conversations"), read(path + "/conversations/" + session + "/messages"),
                read(path + "/requirements"), read(item + "/changes"), read(path + "/change-requests"),
                jdbc.queryForObject("SELECT extracted_through FROM conversation WHERE session_id = ?", Long.class, session));
    }

    private JsonNode interview(String question) throws Exception {
        return send(post(WORKFLOW), Map.of("scenarioId", "study-room", "message", question), 200);
    }

    private JsonNode ask(long project, String question) throws Exception {
        return send(post(PROJECTS + project + "/requirements/ask"), Map.of("question", question), 200);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int expected) throws Exception {
        var response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private JsonNode read(String path) throws Exception {
        var response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }
}

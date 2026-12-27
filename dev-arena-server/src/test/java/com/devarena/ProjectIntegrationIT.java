package com.devarena;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
class ProjectIntegrationIT extends MySqlIntegrationTestSupport {

    private static MockLearnerApp app;
    private static MockLearnerApp other;

    @DynamicPropertySource
    static void learnerApplications(DynamicPropertyRegistry registry) throws IOException {
        app = new MockLearnerApp();
        other = new MockLearnerApp();
        registry.add("devarena.integration.allowed-ports", () -> app.port() + "," + other.port());
        registry.add("devarena.integration.timeout-ms", () -> 5000);
    }

    @AfterAll
    static void stopApplications() {
        app.close();
        other.close();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    ProjectService projects;

    @Autowired
    JdbcTemplate jdbc;

    private long projectId;
    private String path;

    @BeforeEach
    void reset() {
        app.reply(MockLearnerApp.MANIFEST);
        other.reply(MockLearnerApp.MANIFEST);
        projectId = create("study-room");
        path = path(projectId);
    }

    @Test
    void incidentPreflightOnlyUsesTheLastSavedBindingAndStaysScopedToItsProject() throws Exception {
        String url = "/api/v1/projects/" + projectId + "/incidents/preflight";
        int calls = app.calls();
        var unbound = send(get(url), 200);
        assertThat(unbound.at("/incidents/0/reason").asString()).isEqualTo("INTEGRATION_NOT_BOUND");
        assertThat(unbound.get("total").asInt()).isEqualTo(3);
        assertThat(unbound.get("ready").asInt()).isZero();
        assertThat(unbound.get("blocked").asInt()).isEqualTo(3);
        assertThat(unbound.get("unsupported").asInt()).isZero();
        send(bind(0, app.url()), 200);
        assertThat(send(get(url), 200).at("/incidents/0/reason").asString()).isEqualTo("INTEGRATION_NOT_CONNECTED");
        assertThat(app.calls()).isEqualTo(calls);
        var binding = send(check(1), 200);
        var preflight = send(get(url), 200);
        assertThat(preflight.at("/incidents/0/reason").asString()).isEqualTo("MISSING_CAPABILITIES");
        assertThat(preflight.at("/incidents/0/missingCapabilities").valueStream().map(JsonNode::asString).toList())
                .containsExactly("QUERY_AVAILABLE_SEATS", "CREATE_RESERVATION", "CANCEL_RESERVATION");
        assertThat(preflight.at("/incidents/2/reason").asString()).isEqualTo("DEPENDENCY_UNAVAILABLE");
        assertThat(preflight.at("/incidents/2/missingCapabilities/0").asString()).isEqualTo("RESERVATION_NOTIFICATION");
        assertThat(send(get(path), 200)).isEqualTo(binding);
        assertThat(app.calls()).isEqualTo(calls + 1);

        long tea = create("tea-shop");
        var empty = send(get("/api/v1/projects/" + tea + "/incidents/preflight"), 200);
        assertThat(empty.get("incidents").size()).isZero();
        assertThat(empty.get("total").asInt()).isZero();
        assertThat(send(get("/api/v1/projects/" + Long.MAX_VALUE + "/incidents/preflight"), 404)
                .get("code").asString()).isEqualTo("PROJECT_NOT_FOUND");
        send(get("/api/v1/projects/0/incidents/preflight"), 400);
        projects.update(projectId, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(send(get(url), 200).at("/incidents/1/reason").asString()).isEqualTo("PROJECT_ARCHIVED");
        jdbc.update("UPDATE project SET scenario_revision = 1 WHERE id = ?", projectId);
        assertThat(send(get(url), 409).get("code").asString()).isEqualTo("PROJECT_SCENARIO_UNAVAILABLE");
        assertThat(app.calls()).isEqualTo(calls + 1);
    }

    @Test
    void bindingDoesNotContactTheAppAndAReadReturnsTheLastCheckedSnapshot() throws Exception {
        int calls = app.calls();
        var initial = send(get(path), 200);
        assertThat(initial.get("version").asInt()).isZero();
        assertThat(initial.get("status").asString()).isEqualTo("UNBOUND");
        assertThat(initial.get("baseUrl").isNull()).isTrue();
        assertThat(send(check(0), 409).get("code").asString()).isEqualTo("INTEGRATION_NOT_BOUND");
        var bound = send(bind(0, "http://localhost:" + app.port() + "/"), 200);
        assertThat(bound.get("baseUrl").asString()).isEqualTo(app.url());
        assertThat(bound.get("version").asInt()).isOne();
        assertThat(bound.get("status").asString()).isEqualTo("UNCHECKED");
        assertThat(send(get(path), 200)).isEqualTo(bound);
        assertThat(app.calls()).isEqualTo(calls);

        Instant before = Instant.now().minusSeconds(1);
        var checked = send(check(1), 200);
        assertThat(checked.get("projectId").asLong()).isEqualTo(projectId);
        assertThat(checked.get("version").asInt()).isEqualTo(2);
        assertThat(checked.get("status").asString()).isEqualTo("CONNECTED");
        assertThat(checked.get("manifest")).isEqualTo(json.readTree(MockLearnerApp.MANIFEST));
        assertThat(checked.get("durationMs").asInt()).isNotNegative();
        assertThat(Instant.parse(checked.get("checkedAt").asString())).isBetween(before, Instant.now());
        assertThat(send(get(path), 200)).isEqualTo(checked);
        assertThat(send(bind(2, app.url()), 200)).isEqualTo(checked);
        assertThat(app.calls()).isEqualTo(calls + 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conversation WHERE project_id = ?", Long.class, projectId))
                .isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM agent_execution WHERE project_id = ?", Long.class, projectId))
                .isZero();
    }

    @Test
    void failedChecksReplaceSuccessAndNeverPersistAnUntrustedResponse() throws Exception {
        send(bind(0, app.url()), 200);
        send(check(1), 200);
        app.reply("{\"secret\":\"private-details\"}");
        var failed = send(check(2), 200);
        assertThat(failed.get("status").asString()).isEqualTo("FAILED");
        assertThat(failed.get("errorCode").asString()).isEqualTo("INVALID_MANIFEST");
        assertThat(failed.get("message").asString()).isNotBlank();
        assertThat(failed.get("manifest").isNull()).isTrue();
        assertThat(send(get(path), 200)).isEqualTo(failed);
        var record = jdbc.queryForMap("SELECT * FROM project_integration WHERE project_id = ?", projectId);
        assertThat(record.get("manifest")).isNull();
        assertThat(record.toString()).doesNotContain("private-details");
        app.reply(MockLearnerApp.MANIFEST);
        var recovered = send(check(3), 200);
        assertThat(recovered.get("status").asString()).isEqualTo("CONNECTED");
        assertThat(recovered.get("errorCode").isNull()).isTrue();

        var changed = send(bind(4, other.url()), 200);
        assertThat(changed.get("status").asString()).isEqualTo("UNCHECKED");
        assertThat(changed.get("checkedAt").isNull()).isTrue();
        assertThat(changed.get("manifest").isNull()).isTrue();
        assertThat(changed.get("durationMs").isNull()).isTrue();
        var unbound = send(unbind(5), 200);
        assertThat(unbound.get("version").asInt()).isEqualTo(6);
        assertThat(unbound.get("status").asString()).isEqualTo("UNBOUND");
        assertThat(send(get(path), 200)).isEqualTo(unbound);
        assertThat(send(unbind(6), 200)).isEqualTo(unbound);
    }

    @Test
    void projectScopeDeterminesTheExpectedScenarioAndAllowedActions() throws Exception {
        send(bind(0, app.url()), 200);
        var room = send(check(1), 200);
        String tea = path(create("tea-shop"));
        assertThat(send(get(tea), 200).get("status").asString()).isEqualTo("UNBOUND");
        send(put(tea).content(json.writeValueAsBytes(Map.of("version", 0, "baseUrl", app.url()))), 200);
        var mismatch = send(post(tea + "/check").content("{\"version\":1}"), 200);
        assertThat(mismatch.get("errorCode").asString()).isEqualTo("SCENARIO_MISMATCH");
        app.reply(MockLearnerApp.MANIFEST.replace("study-room", "tea-shop").replace("QUERY_RESERVATION", "QUERY_ORDER"));
        var connected = send(post(tea + "/check").content("{\"version\":2}"), 200);
        assertThat(connected.get("status").asString()).isEqualTo("CONNECTED");
        assertThat(connected.at("/manifest/capabilities/0").asString()).isEqualTo("QUERY_ORDER");
        assertThat(send(get(path), 200)).isEqualTo(room);
    }

    @Test
    void rejectsOutdatedVersionsUnknownFieldsAndInvalidAddressesBeforeSending() throws Exception {
        int calls = app.calls();
        send(put(path).content("{}"), 400);
        send(bind(-1, app.url()), 400);
        send(bind(0, app.url() + "/custom"), 400);
        send(put(path).content("{\"version\":0,\"baseUrl\":\"" + app.url() + "\",\"headers\":{}}"), 400);
        var bound = send(bind(0, app.url()), 200);
        send(post(path + "/check").content("{\"version\":1,\"baseUrl\":\"" + other.url() + "\"}"), 400);
        send(post(path + "/check").content("{\"version\":1.5}"), 400);
        send(delete(path), 400);
        send(unbind(-1), 400);
        assertThat(send(bind(0, other.url()), 409).get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
        assertThat(send(check(0), 409).get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
        assertThat(send(unbind(0), 409).get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
        assertThat(send(get(path(Long.MAX_VALUE)), 404).get("code").asString()).isEqualTo("PROJECT_NOT_FOUND");
        send(get(path(0)), 400);
        assertThat(send(get(path), 200)).isEqualTo(bound);
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void archivedAndOutdatedProjectsRemainReadableButCannotInitiateChecks() throws Exception {
        int calls = app.calls();
        var current = send(bind(0, app.url()), 200);
        projects.update(projectId, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        assertThat(send(check(1), 409).get("code").asString()).isEqualTo("PROJECT_ARCHIVED");
        send(bind(1, other.url()), 409);
        send(unbind(1), 409);
        assertThat(send(get(path), 200)).isEqualTo(current);
        jdbc.update("UPDATE project SET status = 'ACTIVE', scenario_revision = 1 WHERE id = ?", projectId);
        assertThat(send(check(1), 409).get("code").asString()).isEqualTo("PROJECT_SCENARIO_UNAVAILABLE");
        assertThat(send(get(path), 200)).isEqualTo(current);
        assertThat(app.calls()).isEqualTo(calls);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aLateCheckCannotOverwriteARebindingOrAnArchive(boolean archive) throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        app.handle(exchange -> {
            entered.countDown();
            try {
                release.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            MockLearnerApp.send(exchange, 200, "application/json", MockLearnerApp.MANIFEST);
        });
        var bound = send(bind(0, app.url()), 200);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = executor.submit(() -> send(check(1), 409));
            try {
                assertThat(entered.await(4, TimeUnit.SECONDS)).isTrue();
                if (archive) {
                    projects.update(projectId, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
                } else {
                    send(unbind(1), 200);
                    // 即使地址改回原值，旧结果也不能写进新的绑定。
                    bound = send(bind(2, app.url()), 200);
                }
            } finally {
                release.countDown();
            }
            var error = pending.get(6, TimeUnit.SECONDS);
            assertThat(error.get("code").asString()).isEqualTo(archive ? "PROJECT_ARCHIVED" : "INTEGRATION_VERSION_CONFLICT");
            assertThat(send(get(path), 200)).isEqualTo(bound);
        }
    }

    @Test
    void databaseRejectsInconsistentSnapshots() throws Exception {
        var bound = send(bind(0, app.url()), 200);
        assertThatThrownBy(() -> jdbc.update("UPDATE project_integration SET status = 'CONNECTED' WHERE project_id = ?",
                projectId)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE project_integration SET port = 0 WHERE project_id = ?", projectId))
                .isInstanceOf(DataAccessException.class);
        assertThat(send(get(path), 200)).isEqualTo(bound);
    }

    private long create(String scenario) {
        return projects.create(new CreateProjectRequest("接入测试", scenario)).getId();
    }

    private String path(long id) {
        return "/api/v1/projects/" + id + "/integration";
    }

    private MockHttpServletRequestBuilder bind(int version, String baseUrl) throws Exception {
        return put(path).content(json.writeValueAsBytes(Map.of("version", version, "baseUrl", baseUrl)));
    }

    private MockHttpServletRequestBuilder check(int version) throws Exception {
        return post(path + "/check").content(json.writeValueAsBytes(Map.of("version", version)));
    }

    private MockHttpServletRequestBuilder unbind(int version) {
        return delete(path).param("version", Integer.toString(version));
    }

    private JsonNode send(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andExpect(status().is(expected))
                .andReturn().getResponse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("private-details");
        return json.readTree(response.getContentAsByteArray());
    }
}

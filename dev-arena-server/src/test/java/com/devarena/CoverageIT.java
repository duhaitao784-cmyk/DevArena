package com.devarena;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.acceptance.StudyRoomSuite;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class CoverageIT extends MySqlIntegrationTestSupport {

    private static final String PROJECTS = "/api/v1/projects";
    private static final String SUITE = StudyRoomSuite.current().suiteVersion();
    private static final String LAST = "LAST_BOOKABLE_DAY";
    private static final String OUTSIDE = "OUTSIDE_WINDOW";
    private static SampleLearner sample;
    private static MockLearnerApp app;

    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2030-05-31T23:31:00Z"), ZoneOffset.UTC);
        }
    }

    @DynamicPropertySource
    static void applications(DynamicPropertyRegistry properties) throws Exception {
        sample = SampleLearner.start("2030-06-01T07:31");
        app = new MockLearnerApp();
        properties.add("devarena.integration.allowed-ports", () -> app.port() + "," + sample.manifest().getPort());
        properties.add("devarena.integration.timeout-ms", () -> 5000);
    }

    @AfterAll
    static void stop() throws Exception {
        if (app != null) {
            app.close();
        }
        if (sample != null) {
            sample.close();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private long id;
    private String project;
    private String item;
    private String mapping;
    private String coverage;
    private String session;

    @BeforeEach
    void interview() throws Exception {
        var chat = send(post("/api/v1/chat"), Map.of("scenarioId", "study-room", "message", "最多可以提前几天预约？"), 200);
        project = PROJECTS + "/" + chat.get("projectId").asLong();
        session = chat.get("sessionId").asString();
        id = extract();
        item = project + "/requirements/" + id;
        mapping = item + "/acceptance-cases";
        coverage = project + "/acceptance/coverage";
    }

    @Test
    void onlyConfirmedLinksCountAndEditingTheSetDoesNotChangeTheRequirement() throws Exception {
        assertThat(read(coverage).get("total").asInt()).isZero();
        assertThat(read(coverage).get("coverageRate").asDouble()).isZero();
        assertThat(send(get(mapping), null, 409).get("code").asString()).isEqualTo("REQUIREMENT_STATUS_CONFLICT");
        conflict(put(mapping), body(1, 0, LAST), "REQUIREMENT_STATUS_CONFLICT");
        var confirmed = confirm();
        var initial = read(mapping);
        assertThat(initial.get("mappingVersion").asInt()).isZero();
        assertThat(initial.get("caseIds").size()).isZero();
        assertThat(initial.get("suggestedCaseIds")).isEqualTo(json.valueToTree(List.of(LAST, OUTSIDE)));
        assertThat(read(coverage).at("/requirements/0/status").asString()).isEqualTo("UNCOVERED");

        var saved = send(put(mapping), body(2, 0, OUTSIDE, LAST), 200);
        assertThat(saved.get("mappingVersion").asInt()).isOne();
        assertThat(saved.get("caseIds")).isEqualTo(initial.get("suggestedCaseIds"));
        assertThat(send(put(mapping), body(2, 1, LAST, OUTSIDE), 200)).isEqualTo(saved);
        assertThat(read(mapping)).isEqualTo(saved);
        var waiting = read(coverage);
        assertThat(waiting.get("covered").asInt()).isOne();
        assertThat(waiting.get("coverageRate").asDouble()).isEqualTo(100);
        assertThat(waiting.get("notRun").asInt()).isOne();
        assertThat(waiting.get("passed").asInt()).isZero();
        assertThat(waiting.at("/requirements/0/reason").asString()).isEqualTo("NO_RUN");
        assertThat(send(put(mapping), body(2, 1), 200).get("mappingVersion").asInt()).isEqualTo(2);
        assertThat(read(coverage).get("uncovered").asInt()).isOne();
        conflict(put(mapping), body(2, 0, LAST), "MAPPING_VERSION_CONFLICT");
        assertThat(read(item)).isEqualTo(confirmed);
        assertThat(read(item + "/changes").size()).isEqualTo(2);

        send(post(item + "/reopen"), Map.of("version", 2, "reason", "核对窗口"), 200);
        assertThat(read(coverage).get("total").asInt()).isZero();
        send(post(item + "/confirm"), Map.of("version", 3), 200);
        assertThat(read(mapping).get("mappingVersion").asInt()).isZero();
        conflict(put(mapping), body(2, 2, LAST), "REQUIREMENT_VERSION_CONFLICT");
    }

    @Test
    void rejectsInvalidRequestsCrossProjectIdsAndConflictingVersions() throws Exception {
        confirm();
        for (var invalid : List.of(body(2, 0, LAST, LAST), body(2, 0, "create"), body(2, 0, "   "),
                body(0, 0, LAST), body(2, -1, LAST), Map.of("requirementVersion", 2, "mappingVersion", 0),
                Map.of("suiteVersion", SUITE, "requirementVersion", 2, "mappingVersion", 0, "caseIds", List.of(1)))) {
            send(put(mapping), invalid, 400);
        }
        var extra = new HashMap<>(body(2, 0, LAST));
        extra.put("status", "PASSED");
        send(put(mapping), extra, 400);
        var stale = new HashMap<>(body(2, 0, LAST));
        stale.put("suiteVersion", "0.0.1");
        conflict(put(mapping), stale, "ACCEPTANCE_SUITE_CHANGED");
        conflict(put(mapping), body(1, 0, LAST), "REQUIREMENT_VERSION_CONFLICT");
        String other = newProject("study-room") + "/requirements/" + id + "/acceptance-cases";
        assertThat(send(put(other), body(2, 0, LAST), 404).get("code").asString()).isEqualTo("REQUIREMENT_NOT_FOUND");
        send(get(other), null, 404);
        String tea = newProject("tea-shop");
        conflict(get(tea + "/acceptance/coverage"), null, "STUDY_ROOM_REQUIRED");
        conflict(put(tea + "/requirements/" + id + "/acceptance-cases"), body(2, 0, LAST), "STUDY_ROOM_REQUIRED");
        send(get(PROJECTS + "/" + Long.MAX_VALUE + "/acceptance/coverage"), null, 404);
        assertThat(read(mapping).get("mappingVersion").asInt()).isZero();
        jdbc.update("UPDATE requirement_change SET snapshot = JSON_OBJECT('version', 2) "
                + "WHERE requirement_id = ? AND version = 2", id);
        conflict(put(mapping), body(2, 0, LAST), "REQUIREMENT_HISTORY_INCOMPLETE");
    }

    @Test
    void concurrentReplacementsCannotOverwriteOneAnother() throws Exception {
        confirm();
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = pool.submit(() -> race(gate, LAST));
            var second = pool.submit(() -> race(gate, OUTSIDE));
            var results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
            var winner = read(mapping);
            assertThat(winner.get("mappingVersion").asInt()).isOne();
            assertThat(winner.get("caseIds").size()).isOne();
            assertThat(results).contains(winner).anyMatch(result ->
                    "MAPPING_VERSION_CONFLICT".equals(result.path("code").asString("")));
        }
    }

    @Test
    void changeApprovalStartsANewMappingAndKeepsTheOriginalRunReadableAfterUnbindingAndArchive() throws Exception {
        confirm();
        send(put(mapping), body(2, 0, LAST, OUTSIDE), 200);
        send(post("/api/v1/chat"), Map.of("sessionId", session, "message", "顾客需要提前多久取消预约？这个时间能商量吗？"), 200);
        String preference = project + "/requirements/" + extract();
        send(post(preference + "/confirm"), Map.of("version", 1), 200);
        assertThat(read(preference + "/acceptance-cases").get("suggestedCaseIds").size()).isZero();
        connect(sampleUrl());
        String path = execute();
        var original = read(path + "/coverage");
        assertThat(read(coverage)).isEqualTo(original);
        assertThat(original.get("coverageRate").asDouble()).isEqualTo(50);
        assertThat(original.get("passed").asInt()).isOne();
        assertThat(original.get("uncovered").asInt()).isOne();
        assertThat(original.at("/requirements/0/checks/1/code").asString()).isEqualTo("OUTSIDE_BOOKING_WINDOW");
        assertThat(original.at("/requirements/1/status").asString()).isEqualTo("UNCOVERED");
        assertThat(original.toString()).doesNotContain("sourceQuote", "含首尾两天", session);
        var proposal = send(post(project + "/change-requests"), Map.of("requirementId", id, "version", 2,
                "description", "预约窗口仍含首尾两天，按门店当地日期计算。", "reason", "明确口径", "impact", "核对日期边界"), 201);
        assertThat(read(coverage)).isEqualTo(original);
        send(post(project + "/change-requests/" + proposal.get("id").asLong() + "/approve"),
                Map.of("version", 2, "reason", "已核对"), 200);
        assertThat(read(coverage).get("uncovered").asInt()).isEqualTo(2);
        assertThat(read(mapping).get("requirementVersion").asInt()).isEqualTo(3);
        send(put(mapping), body(3, 0, LAST, OUTSIDE), 200);
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("REQUIREMENT_CHANGED");
        String next = execute();
        assertThat(read(coverage).get("passed").asInt()).isOne();
        assertThat(read(next + "/coverage").at("/requirements/0/requirementVersion").asInt()).isEqualTo(3);
        send(post(project + "/integration/check"), Map.of("version", 2), 200);
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("INTEGRATION_CHANGED");
        send(delete(project + "/integration").param("version", "3"), null, 200);
        send(patch(project), Map.of("status", "ARCHIVED"), 200);
        assertThat(read(coverage).get("notRun").asInt()).isOne();
        assertThat(read(mapping).get("mappingVersion").asInt()).isOne();
        conflict(put(mapping), body(3, 1), "PROJECT_ARCHIVED");
        assertThat(read(path + "/coverage")).isEqualTo(original);
        String other = newProject("study-room") + path.substring(project.length()) + "/coverage";
        assertThat(send(get(other), null, 404).get("code").asString()).isEqualTo("ACCEPTANCE_RUN_NOT_FOUND");
    }

    @Test
    void differentiatesAnEmptySnapshotFromMissingLegacyEvidenceAndNeverReusesStaleResults() throws Exception {
        connect(sampleUrl());
        String empty = execute();
        confirm();
        send(put(mapping), body(2, 0, LAST), 200);
        assertThat(read(empty + "/coverage").get("total").asInt()).isZero();
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("NOT_IN_RUN");
        String path = execute();
        var report = read(path);
        var runId = report.get("runId").asString();
        var original = read(coverage);
        assertThat(original.get("passed").asInt()).isOne();
        send(put(mapping), body(2, 1), 200);
        send(put(mapping), body(2, 2, LAST), 200);
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("MAPPING_CHANGED");
        assertThat(read(path + "/coverage")).isEqualTo(original);
        jdbc.update("UPDATE acceptance_run SET suite_version = 'prior' WHERE run_id = ?", runId);
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("SUITE_CHANGED");
        assertThat(read(path + "/coverage").get("passed").asInt()).isOne();
        jdbc.update("UPDATE acceptance_run SET suite_version = ?, scenario_revision = 1 WHERE run_id = ?", SUITE, runId);
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("SCENARIO_CHANGED");
        assertThatThrownBy(() -> jdbc.update("UPDATE acceptance_run SET requirement_snapshot = JSON_OBJECT() "
                + "WHERE run_id = ?", runId)).isInstanceOf(DataAccessException.class);
        jdbc.update("UPDATE acceptance_run SET scenario_revision = 2, requirement_snapshot = NULL WHERE run_id = ?", runId);
        assertThat(read(path)).isEqualTo(report);
        conflict(get(path + "/coverage"), null, "ACCEPTANCE_COVERAGE_UNAVAILABLE");
        assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("NO_SNAPSHOT");
    }

    @Test
    void ambiguousOrDamagedEvidenceCannotTurnIntoAPass() throws Exception {
        confirm();
        send(put(mapping), body(2, 0, LAST), 200);
        connect(sampleUrl());
        String path = execute();
        var report = read(path);
        var runId = report.get("runId").asString();
        var snapshot = jdbc.queryForObject("SELECT requirement_snapshot FROM acceptance_run WHERE run_id = ?",
                String.class, runId);
        var entry = json.readTree(snapshot).get(0);
        for (String invalid : List.of("[null]", "[{}]", snapshot.replace(LAST, ""),
                json.writeValueAsString(List.of(entry, entry)))) {
            jdbc.update("UPDATE acceptance_run SET requirement_snapshot = ? WHERE run_id = ?", invalid, runId);
            assertThat(send(get(path + "/coverage"), null, 500).get("code").asString())
                    .isEqualTo("ACCEPTANCE_REPORT_INVALID");
            assertThat(read(path)).isEqualTo(report);
        }
        jdbc.update("UPDATE acceptance_run SET requirement_snapshot = ?, "
                + "evidence = JSON_SET(evidence, '$.checks[1].id', ?) WHERE run_id = ?", snapshot, LAST, runId);
        assertThat(send(get(coverage), null, 500).get("code").asString()).isEqualTo("ACCEPTANCE_REPORT_INVALID");
        jdbc.update("UPDATE requirement_acceptance SET case_ids = JSON_ARRAY('UNKNOWN') WHERE requirement_id = ?", id);
        assertThat(send(get(mapping), null, 500).get("code").asString()).isEqualTo("MAPPING_INVALID");
    }

    @Test
    void capturesBeforeTheFirstRemoteCallAndDoesNotHoldLocksWhileWaitingForTheLearner() throws Exception {
        confirm();
        send(put(mapping), body(2, 0, LAST), 200);
        app.reply(MockLearnerApp.MANIFEST.replace("\"QUERY_RESERVATION\"",
                "\"QUERY_RESERVATION\",\"QUERY_AVAILABLE_SEATS\",\"CREATE_RESERVATION\",\"CANCEL_RESERVATION\""));
        connect(app.url());
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        app.handle(exchange -> {
            entered.countDown();
            try {
                release.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            MockLearnerApp.send(exchange, 503, "application/json", "{}");
        });
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = pool.submit(this::execute);
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                send(put(mapping), body(2, 1, OUTSIDE), 200);
            } finally {
                release.countDown();
            }
            var previous = read(pending.get(10, TimeUnit.SECONDS) + "/coverage");
            assertThat(previous.at("/requirements/0/caseIds/0").asString()).isEqualTo(LAST);
            assertThat(previous.at("/requirements/0/status").asString()).isEqualTo("BLOCKED");
            assertThat(read(coverage).at("/requirements/0/reason").asString()).isEqualTo("MAPPING_CHANGED");
        }
    }

    private long extract() throws Exception {
        var results = send(post(project + "/requirements/extract"), Map.of("sessionId", session), 200);
        return results.at("/created/0/id").asLong();
    }

    private JsonNode confirm() throws Exception {
        return send(post(item + "/confirm"), Map.of("version", 1), 200);
    }

    private String newProject(String scenario) throws Exception {
        var result = send(post(PROJECTS), Map.of("scenarioId", scenario, "name", "另一项目"), 201);
        return PROJECTS + "/" + result.get("id").asLong();
    }

    private String sampleUrl() {
        return "http://127.0.0.1:" + sample.manifest().getPort();
    }

    private void connect(String url) throws Exception {
        send(put(project + "/integration"), Map.of("baseUrl", url, "version", 0), 200);
        var result = send(post(project + "/integration/check"), Map.of("version", 1), 200);
        assertThat(result.get("status").asString()).isEqualTo("CONNECTED");
    }

    private String execute() throws Exception {
        var run = send(post(project + "/acceptance/run"), Map.of("version", 2), 200);
        return project + "/acceptance/runs/" + run.get("runId").asString();
    }

    private Map<String, Object> body(int requirementVersion, int mappingVersion, String... ids) {
        return Map.of("requirementVersion", requirementVersion, "mappingVersion", mappingVersion,
                "suiteVersion", SUITE, "caseIds", List.of(ids));
    }

    private JsonNode race(CyclicBarrier barrier, String caseId) throws Exception {
        var request = put(mapping).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(body(2, 0, caseId)));
        barrier.await(5, TimeUnit.SECONDS);
        var response = mvc.perform(request).andReturn().getResponse();
        assertThat(response.getStatus()).isIn(200, 409);
        return json.readTree(response.getContentAsByteArray());
    }

    private void conflict(MockHttpServletRequestBuilder request, Object body, String code) throws Exception {
        assertThat(send(request, body, 409).get("code").asString()).isEqualTo(code);
    }

    private JsonNode read(String path) throws Exception {
        var response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
        if (path.endsWith("/coverage") || path.endsWith("/acceptance-cases")) {
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        }
        return json.readTree(response.getContentAsByteArray());
    }

    private JsonNode send(MockHttpServletRequestBuilder request, Object body, int expected) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        }
        var result = mvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse();
        return json.readTree(result.getContentAsByteArray());
    }
}

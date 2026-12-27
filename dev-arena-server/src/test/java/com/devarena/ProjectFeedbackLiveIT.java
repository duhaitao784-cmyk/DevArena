package com.devarena;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.execution.ExecutionMonitor;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.service.ProjectService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"deepseek", "mysql"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ProjectFeedbackLiveIT extends MySqlIntegrationTestSupport {

    private static final String ANSWER = """
            {"summary":"先把已有问答整理成可供核实的需求。","strengths":[],
             "nextSteps":[{"metric":"TURN_ANALYSIS","action":"继续提取已保存的问答，保留原始引文。",
              "verify":"复盘中不再出现待分析的问答。"}]}
            """;
    private static MockChatProvider provider;

    @DynamicPropertySource
    static void localProvider(DynamicPropertyRegistry properties) throws IOException {
        provider = new MockChatProvider("");
        properties.add("spring.ai.deepseek.chat.base-url", provider::baseUrl);
        properties.add("DEEPSEEK_API_KEY", () -> MockChatProvider.API_KEY);
        properties.add("DEEPSEEK_MODEL", () -> "local-test-model");
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectService projects;
    @Autowired JdbcTemplate jdbc;

    private long project;
    private String base;
    private int initialCalls;

    @BeforeEach
    void pendingTurn() throws Exception {
        project = projects.create(new CreateProjectRequest("私有测试名称", "study-room")).getId();
        base = "/api/v1/projects/" + project;
        provider.replyWith("私有预约答复，窗口只看当天。");
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of(
                "projectId", project, "message", "内部代号青竹，门店的预约时间怎么算？"))))
                .andExpect(status().isOk());
        initialCalls = provider.requestCount();
        provider.replyWith(ANSWER);
    }

    private MockHttpServletResponse generate(String body, int code) throws Exception {
        return mvc.perform(post(base + "/review/feedback").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(code)).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().exists(ExecutionMonitor.HEADER)).andReturn().getResponse();
    }

    private MockHttpServletResponse live(int code) throws Exception {
        return generate("{\"mode\":\"LIVE\"}", code);
    }

    private JsonNode read(String url) throws Exception {
        var response = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private JsonNode trace(MockHttpServletResponse result) throws Exception {
        return read(base + "/executions/" + result.getHeader(ExecutionMonitor.HEADER));
    }

    @Test
    void demoIsOfflineAndOneLiveCallReceivesOnlyAnonymousCounters() throws Exception {
        var score = read(base + "/review/score");
        var demo = generate("{}", 200);
        var local = json.readTree(demo.getContentAsByteArray());
        assertThat(local.get("provider").asString()).isEqualTo("demo");
        assertThat(provider.requestCount()).isEqualTo(initialCalls);
        var response = live(200);
        var result = json.readTree(response.getContentAsByteArray());
        assertThat(result.get("mode").asString()).isEqualTo("LIVE");
        assertThat(result.get("provider").asString()).isEqualTo("deepseek");
        assertThat(result.get("assessment")).isEqualTo(score);
        assertThat(result.get("summary").asString()).isEqualTo("先把已有问答整理成可供核实的需求。");
        assertThat(result.at("/nextSteps/0/action").asString()).contains("保留原始引文");
        String id = response.getHeader("X-Report-Id");
        assertThat(id).isEqualTo(response.getHeader(ExecutionMonitor.HEADER));
        var stored = read(response.getHeader("Location"));
        assertThat(stored.get("feedback")).isEqualTo(result);
        // 待分析问答的 source 包含 /messages 路径，不应保存模型请求的 messages 数组或访谈原文。
        assertThat(stored.toString()).doesNotContain("私有", "青竹", "\"messages\":", "thinking", MockChatProvider.API_KEY);
        var reports = read(base + "/review/reports?mode=LIVE").get("reports");
        assertThat(reports.size()).isOne();
        assertThat(reports.at("/0/reportId").asString()).isEqualTo(id);
        assertThat(reports.at("/0/provider").asString()).isEqualTo("deepseek");
        assertThat(reports.toString()).doesNotContain("保留原始引文");
        assertThat(read(base + "/review/reports?mode=DEMO").get("reports").size()).isOne();
        var comparison = read(base + "/review/reports/compare?fromReportId=" + demo.getHeader("X-Report-Id")
                + "&toReportId=" + id);
        assertThat(comparison.at("/from/provider").asString()).isEqualTo("demo");
        assertThat(comparison.at("/to/provider").asString()).isEqualTo("deepseek");
        assertThat(comparison.get("nextSteps")).isEqualTo(result.get("nextSteps"));
        assertThat(comparison.at("/progress/improved").size()).isZero();
        assertThat(comparison.at("/progress/regressed").size()).isZero();
        comparison.get("dimensions").forEach(area -> area.get("items").forEach(item ->
                assertThat(item.get("change").asString()).isEqualTo("UNCHANGED")));
        assertThat(comparison.toString()).doesNotContain("私有", "青竹", "thinking", MockChatProvider.API_KEY);
        for (var key : List.of("priority", "source", "evidence", "metric", "goal")) {
            assertThat(result.at("/nextSteps/0/" + key)).isEqualTo(local.at("/nextSteps/0/" + key));
        }
        assertThat(provider.requestCount()).isEqualTo(initialCalls + 1);
        var request = provider.lastRequest();
        assertThat(request.at("/thinking/type").asString()).isEqualTo("disabled");
        assertThat(request.at("/max_tokens").asInt()).isEqualTo(4096);
        assertThat(request.path("tools").size()).isZero();
        assertThat(request.get("messages").size()).isEqualTo(2);
        assertThat(request.toString()).doesNotContain("内部代号青竹", "私有测试名称", "私有预约答复", "projectId",
                "sessionId", "scenarioId", "source", "http://", "runId", "私有", "/api/", MockChatProvider.API_KEY);
        var trace = trace(response);
        assertThat(trace.at("/execution/modelCalls").asInt()).isOne();
        assertThat(trace.at("/execution/toolCalls").asInt()).isZero();
        assertThat(trace.at("/execution/totalTokens").asInt()).isEqualTo(15);
        assertThat(trace.at("/steps/0/calls/0/name").asString()).isEqualTo("deepseek");
        assertThat(trace.toString()).doesNotContain("保留原始引文", "私有", "项目评审员", "青竹");
        assertThat(read(base + "/review/score")).isEqualTo(score);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM message WHERE project_id=?", Long.class, project)).isEqualTo(2);
    }

    @Test
    void failedOrMalformedResponsesStayPrivateAndNeverRetryOrReturnDemo(CapturedOutput logs) throws Exception {
        var score = read(base + "/review/score");
        for (var reply : List.of(ANSWER.replace("TURN_ANALYSIS", "SOURCE_TRACE"),
                ANSWER.replace("\"summary\":", "\"score\":100,\"summary\":"),
                ANSWER.replace("继续提取", "private-review-result"), "private-review-result")) {
            provider.replyWith(reply);
            assertFailure(502, "INVALID_REVIEW_RESPONSE");
        }
        provider.respondUsing(ignored -> List.of(Map.of("id", "call-x", "type", "function",
                "function", Map.of("name", "searchRequirements", "arguments", "{}"))));
        assertFailure(502, "INVALID_REVIEW_RESPONSE");
        provider.respondUsing(ignored -> new MockChatProvider.Completion(ANSWER, 13, 9, "length"));
        assertFailure(429, "OUTPUT_TOKEN_LIMIT");
        provider.respondUsing(ignored -> new MockChatProvider.Completion(ANSWER, 32768, 10, "stop"));
        assertFailure(429, "TOKEN_BUDGET_EXCEEDED");
        provider.replyWith(null);
        assertFailure(502, "MODEL_ERROR");
        assertThat(provider.requestCount()).isEqualTo(initialCalls + 8);
        assertThat(read(base + "/review/reports").get("reports").size()).isZero();
        assertThat(logs.getAll()).doesNotContain("private-review-result", "private-detail", MockChatProvider.API_KEY);
        assertThat(read(base + "/review/score")).isEqualTo(score);
        provider.replyWith(ANSWER);
        live(200);
        assertThat(provider.requestCount()).isEqualTo(initialCalls + 9);
    }

    private void assertFailure(int status, String code) throws Exception {
        var result = live(status);
        assertThat(result.getHeader("X-Report-Id")).isNull();
        assertThat(result.getHeader("Location")).isNull();
        var text = result.getContentAsString(StandardCharsets.UTF_8);
        var detail = trace(result);
        assertThat(text).contains(code).doesNotContain("private-review-result", "private-detail",
                "保留原始引文", MockChatProvider.API_KEY, "私有", "青竹", "nextSteps");
        assertThat(detail.at("/execution/status").asString()).isEqualTo("FAILED");
        assertThat(detail.at("/execution/errorCode").asString()).isEqualTo(code);
        assertThat(detail.at("/execution/modelCalls").asInt()).isOne();
        assertThat(detail.at("/execution/toolCalls").asInt()).isZero();
        assertThat(detail.toString()).doesNotContain("private-review-result", "private-detail", "保留原始引文");
    }

    @Test
    void sameProjectCannotDoubleSubmitAndCommandsDoNotLockTheScoreOrRewriteItsSnapshot() throws Exception {
        var start = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var initial = read(base + "/review/score");
        provider.respondUsing(request -> {
            start.countDown();
            try {
                if (!finish.await(10, TimeUnit.SECONDS)) {
                    return null;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            return ANSWER;
        });
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> live(200));
            try {
                assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                var busy = live(409);
                assertThat(busy.getContentAsString()).contains("PROJECT_REVIEW_BUSY");
                assertThat(trace(busy).at("/execution/modelCalls").asInt()).isZero();
                assertThat(provider.requestCount()).isEqualTo(initialCalls + 1);
                jdbc.update("UPDATE conversation SET extracted_through=2 WHERE project_id=?", project);
                assertThat(read(base + "/review/score").at("/points/earned").asInt()).isEqualTo(5);
                assertThat(json.readTree(generate("{}", 200).getContentAsByteArray()).at("/provider").asString())
                        .isEqualTo("demo");
            } finally {
                finish.countDown();
            }
            var response = first.get(5, TimeUnit.SECONDS);
            var result = json.readTree(response.getContentAsByteArray());
            assertThat(result.get("assessment")).isEqualTo(initial);
            assertThat(result.at("/assessment/points/earned").asInt()).isZero();
            assertThat(read(response.getHeader("Location")).get("feedback")).isEqualTo(result);
            assertThat(read(base + "/review/reports/latest").get("feedback")).isEqualTo(result);
            assertThat(read(base + "/review/reports").get("reports").size()).isEqualTo(2);
            assertThat(provider.requestCount()).isEqualTo(initialCalls + 1);
        }
    }

    @Test
    void storageFailureReturnsTheValidatedReviewAndItsIdWithoutChargingAgain(CapturedOutput logs) throws Exception {
        jdbc.execute("ALTER TABLE project_review_report ADD CONSTRAINT refuse_report CHECK (project_id <> " + project + ")");
        try {
            int start = logs.getAll().length();
            var response = live(503);
            var failure = json.readTree(response.getContentAsByteArray());
            assertThat(response.getHeader("Location")).isNull();
            assertThat(response.getHeader("X-Report-Id")).isNull();
            assertThat(failure.get("code").asString()).isEqualTo("PROJECT_REPORT_SAVE_FAILED");
            assertThat(failure.get("reportId").asString()).isEqualTo(response.getHeader(ExecutionMonitor.HEADER));
            assertThat(failure.at("/feedback/nextSteps/0/action").asString()).contains("保留原始引文");
            assertThat(failure.at("/feedback/assessment")).isEqualTo(read(base + "/review/score"));
            assertThat(failure.toString()).doesNotContain("refuse_report", "INSERT INTO", "私有", MockChatProvider.API_KEY);
            assertThat(read(base + "/review/reports").get("reports").size()).isZero();
            var trace = trace(response);
            assertThat(trace.at("/execution/status").asString()).isEqualTo("FAILED");
            assertThat(trace.at("/execution/errorCode").asString()).isEqualTo("PROJECT_REPORT_SAVE_FAILED");
            assertThat(trace.at("/execution/modelCalls").asInt()).isOne();
            assertThat(provider.requestCount()).isEqualTo(initialCalls + 1);
            assertThat(logs.getAll().substring(start)).contains(failure.get("reportId").asString())
                    .doesNotContain("保留原始引文", "私有预约答复", "refuse_report", MockChatProvider.API_KEY);
        } finally {
            jdbc.execute("ALTER TABLE project_review_report DROP CONSTRAINT refuse_report");
        }
        generate("{}", 200);
        assertThat(read(base + "/review/reports").get("reports").size()).isOne();
        assertThat(provider.requestCount()).isEqualTo(initialCalls + 1);
    }
}

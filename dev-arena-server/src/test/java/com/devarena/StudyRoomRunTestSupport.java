package com.devarena;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.devarena.integration.service.NotificationSimulator;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.service.ProjectService;
import com.sun.net.httpserver.HttpExchange;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 自习室端到端测试共用固定业务时钟、独立的学员进程和可改写回执的本地代理。 */
@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
@Import(StudyRoomRunTestSupport.TestTime.class)
abstract class StudyRoomRunTestSupport extends MySqlIntegrationTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class TestTime {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2030-05-31T23:31:00Z"), ZoneOffset.UTC);
        }
    }

    private static HttpClient http;
    static SampleLearner sample;
    static MockLearnerApp app;

    @DynamicPropertySource
    static void applications(DynamicPropertyRegistry properties) throws Exception {
        http = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
        sample = SampleLearner.start("2030-06-01T07:31");
        app = new MockLearnerApp();
        properties.add("devarena.integration.allowed-ports", () -> app.port() + "," + sample.manifest().getPort());
        properties.add("devarena.integration.timeout-ms", () -> 5000);
    }

    @AfterAll
    static void stop() throws Exception {
        if (http != null) {
            http.shutdownNow();
        }
        if (app != null) {
            app.close();
        }
        if (sample != null) {
            sample.close();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ProjectService projects;
    @Autowired JdbcTemplate jdbc;

    long project;
    String integration;
    String run;
    String history;
    String incidents;

    @BeforeEach
    void setup() {
        project = projects.create(new CreateProjectRequest("自习室验收", "study-room")).getId();
        integration = "/api/v1/projects/" + project + "/integration";
        run = "/api/v1/projects/" + project + "/acceptance/run";
        history = "/api/v1/projects/" + project + "/acceptance/runs";
        incidents = "/api/v1/projects/" + project + "/incidents";
        app.handle(exchange -> forward(exchange).send(exchange));
    }

    JsonNode seats() throws Exception {
        return send(get(integration + "/study-room/seats/available").param("date", "2030-06-02")
                .param("startTime", "09:00").param("endTime", "11:00").param("version", "2"), 200);
    }

    JsonNode connect(String url) throws Exception {
        send(put(integration).content(json.writeValueAsBytes(Map.of("version", 0, "baseUrl", url))), 200);
        var snapshot = send(post(integration + "/check").content("{\"version\":1}"), 200);
        assertThat(snapshot.get("status").asString()).isEqualTo("CONNECTED");
        return snapshot;
    }

    MockHttpServletRequestBuilder request() {
        return post(run).content("{\"version\":2}");
    }

    JsonNode execute() throws Exception {
        var report = send(request(), 200);
        var restored = send(get(history + "/" + report.get("runId").asString()), 200);
        assertThat(restored).isEqualTo(report);
        assertThat(report.get("total").asInt()).isEqualTo(15);
        int total = 0;
        for (var field : List.of("passed", "failed", "blocked", "skipped")) {
            int count = report.get(field).asInt();
            assertThat(report.get("checks").valueStream()
                    .filter(check -> check.get("status").asString().equalsIgnoreCase(field)).count()).isEqualTo(count);
            total += count;
        }
        assertThat(total).isEqualTo(15);
        return report;
    }

    String expectDrillResult(String baseline, String topic, String expected) throws Exception {
        var report = send(post(incidents + "/" + topic + "/run").content(json.writeValueAsBytes(Map.of(
                "integrationVersion", 2, "catalogRevision", 1, "acceptanceRunId", baseline))), 200);
        assertThat(report.get("code").asString()).as(report.toString()).isEqualTo(expected);
        return report.get("runId").asString();
    }

    void error(MockHttpServletRequestBuilder request, String code) throws Exception {
        assertThat(send(request, 409).get("code").asString()).isEqualTo(code);
    }

    JsonNode send(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andExpect(status().is(expected))
                .andReturn().getResponse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("private-details");
        return json.readTree(response.getContentAsByteArray());
    }

    record Reply(int status, String body) {
        void send(HttpExchange exchange) throws IOException {
            MockLearnerApp.send(exchange, status, "application/json", body);
        }
    }

    /** 等待两次抢座请求同时到达，再将抢座和通知演练转给支持回调的学员应用。 */
    void forwardRaceAndNotification(SampleLearner learner) {
        var pair = new CountDownLatch(2);
        app.handle(exchange -> {
            if (exchange.getRequestURI().getPath().endsWith("/reservations") && pair.getCount() > 0) {
                pair.countDown();
                try {
                    if (!pair.await(3, TimeUnit.SECONDS)) {
                        throw new IOException("抢座请求未同时到达");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException(ex);
                }
            }
            forward(exchange, exchange.getRequestBody().readAllBytes(), learner,
                    exchange.getRequestHeaders().getFirst(NotificationSimulator.TOKEN_HEADER)).send(exchange);
        });
    }

    /** 故障用例仍执行真实业务，只在测试指定的步骤改写回执。 */
    Reply forward(HttpExchange exchange) throws IOException {
        return forward(exchange, exchange.getRequestBody().readAllBytes());
    }

    Reply forward(HttpExchange exchange, byte[] body) throws IOException {
        return forward(exchange, body, sample, null);
    }

    Reply forward(HttpExchange exchange, byte[] body, SampleLearner learner, String token) throws IOException {
        var uri = exchange.getRequestURI();
        var request = HttpRequest.newBuilder(learner.manifest().resolve(uri)).timeout(Duration.ofSeconds(4));
        if (token != null) {
            request.header(NotificationSimulator.TOKEN_HEADER, token);
        }
        String id = exchange.getRequestHeaders().getFirst("X-DevArena-Project-Id");
        if (id != null) {
            request.header("X-DevArena-Project-Id", id);
        }
        if ("POST".equals(exchange.getRequestMethod())) {
            request.header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        }
        try {
            var reply = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            return new Reply(reply.statusCode(), reply.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException(ex);
        }
    }
}

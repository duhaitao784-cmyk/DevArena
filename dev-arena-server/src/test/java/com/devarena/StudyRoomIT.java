package com.devarena;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.sun.net.httpserver.HttpHandler;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
@ActiveProfiles({"demo", "mysql"})
@AutoConfigureMockMvc
class StudyRoomIT extends MySqlIntegrationTestSupport {

    private static final String MANIFEST = MockLearnerApp.MANIFEST.replace("\"QUERY_RESERVATION\"",
            "\"QUERY_AVAILABLE_SEATS\",\"CREATE_RESERVATION\",\"QUERY_RESERVATION\",\"CANCEL_RESERVATION\"");
    private static final String CREATE = """
            {"requestId":"req_1","customerId":"alice","seatId":"S001",
             "date":"2030-06-02","startTime":"09:00","endTime":"10:00"}
            """;
    private static final String OWNER = "{\"customerId\":\"alice\"}";
    private static final String LEARNER = "/dev-arena/v1/study-room";
    private static MockLearnerApp app;

    @DynamicPropertySource
    static void learnerApplication(DynamicPropertyRegistry registry) throws IOException {
        app = new MockLearnerApp();
        registry.add("devarena.integration.allowed-ports", app::port);
        registry.add("devarena.integration.timeout-ms", () -> 5000);
    }

    @AfterAll
    static void stop() {
        app.close();
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    ProjectService projects;

    private long project;
    private String integration;
    private String room;
    private String reservations;
    private String reservation;
    private String available;
    private volatile Request received;

    @BeforeEach
    void setup() {
        app.reply(MANIFEST);
        project = projects.create(new CreateProjectRequest("自习室联调", "study-room")).getId();
        integration = "/api/v1/projects/" + project + "/integration";
        room = integration + "/study-room";
        reservations = room + "/reservations";
        reservation = """
                {"projectId":%d,"reservationId":"R-01","requestId":"req_1","customerId":"alice","seatId":"S001",
                 "date":"2030-06-02","startTime":"09:00","endTime":"10:00","status":"CONFIRMED"}
                """.formatted(project);
        available = """
                {"projectId":%d,"date":"2030-06-02","startTime":"09:00","endTime":"10:00","availableSeatIds":["S001"]}
                """.formatted(project);
    }

    @Test
    void sendsOnlyProtocolFieldsAndPreservesTheLastManualCheck() throws Exception {
        var snapshot = connect();
        reply(200, available);
        assertThat(send(seats(), 200)).isEqualTo(json.readTree(available));
        assertThat(received.path()).isEqualTo("GET " + LEARNER + "/seats/available");
        assertThat(received.query().split("&")).containsExactlyInAnyOrder("date=2030-06-02", "startTime=09%3A00", "endTime=10%3A00");
        assertThat(received.body()).isEmpty();

        reply(201, reservation);
        var result = send(create().header("Authorization", "private-details").header("Cookie", "private-details")
                .header("X-DevArena-Project-Id", "999"), 201);
        assertThat(result).isEqualTo(json.readTree(reservation));
        assertThat(received.path()).isEqualTo("POST " + LEARNER + "/reservations");
        assertThat(received.project()).isEqualTo(Long.toString(project));
        assertThat(received.forwarded()).isFalse();
        assertThat(received.query()).isNull();
        assertThat(received.type()).startsWith("application/x-www-form-urlencoded");
        assertThat(received.body().split("&")).containsExactlyInAnyOrder("requestId=req_1", "customerId=alice",
                "seatId=S001", "date=2030-06-02", "startTime=09%3A00", "endTime=10%3A00");

        reply(200, reservation);
        assertThat(send(create(), 200)).isEqualTo(result);
        assertThat(send(find(), 200)).isEqualTo(result);
        assertThat(received.path()).isEqualTo("GET " + LEARNER + "/reservations/R-01");
        assertThat(received.query()).isEqualTo("customerId=alice");

        reply(200, reservation.replace("CONFIRMED", "CANCELLED"));
        var cancelled = send(cancel(), 200);
        assertThat(received.path()).isEqualTo("POST " + LEARNER + "/reservations/R-01/cancel");
        assertThat(received.body()).isEqualTo("customerId=alice");
        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(send(create(), 200)).isEqualTo(cancelled);
        assertThat(send(get(integration), 200)).isEqualTo(snapshot);
    }

    @Test
    void rejectsInvalidInputWithoutContactingTheLearner() throws Exception {
        connect();
        int calls = app.calls();
        for (String body : List.of("{}", "null", CREATE.replace("\"req_1\"", "10"), CREATE.replace("alice", ""),
                CREATE.replace("req_1", "a".repeat(65)), CREATE.replace("S001", "room/seat"),
                CREATE.replace("06-02", "02-30"), CREATE.replace("09:00", "9:00"), CREATE.replace("09:00", "10:00"),
                CREATE.replace("10:00", "24:00"), CREATE.replace("{", "{\"projectId\":1,"))) {
            error(create().content(body), 400, "INVALID_REQUEST");
        }
        error(post(reservations).content(CREATE), 400, "INVALID_REQUEST");
        error(post(reservations).param("version", "-1").content(CREATE), 400, "INVALID_REQUEST");
        error(cancel().content("{\"customerId\":\"alice\",\"reason\":\"private-details\"}"), 400, "INVALID_REQUEST");
        error(get(reservations + "/bad.id").param("version", "2").param("customerId", "alice"), 400, "INVALID_REQUEST");
        error(get(room + "/seats/available").param("version", "2"), 400, "INVALID_REQUEST");
        assertThat(app.calls()).isEqualTo(calls);
    }

    @Test
    void requiresTheRightProjectVersionAndAConnectedDeclaredCapability() throws Exception {
        int before = app.calls();
        error(post(reservations).param("version", "0").content(CREATE), 409, "INTEGRATION_NOT_CONNECTED");
        var tea = projects.create(new CreateProjectRequest("茶饮店", "tea-shop")).getId();
        error(post("/api/v1/projects/" + tea + "/integration/study-room/reservations").param("version", "0")
                .content(CREATE), 409, "STUDY_ROOM_REQUIRED");
        bind();
        error(post(reservations).param("version", "1").content(CREATE), 409, "INTEGRATION_NOT_CONNECTED");
        assertThat(app.calls()).isEqualTo(before);
        app.reply(MockLearnerApp.MANIFEST);
        check();
        error(post(reservations).param("version", "1").content(CREATE), 409, "INTEGRATION_VERSION_CONFLICT");
        error(create(), 409, "CAPABILITY_NOT_DECLARED");
        projects.update(project, new UpdateProjectRequest(null, Project.Status.ARCHIVED));
        error(find(), 409, "PROJECT_ARCHIVED");
        assertThat(app.calls()).isEqualTo(before + 1);
    }

    @Test
    void aChangedManifestBlocksWritesUntilTheNextManualCheck() throws Exception {
        var snapshot = connect();
        int before = app.calls();
        for (String changed : List.of(MANIFEST.replace("1.0.0", "1.0.1"), MANIFEST.replace("UP", "DOWN"),
                MockLearnerApp.MANIFEST, MANIFEST.replace("study-room", "tea-shop"))) {
            app.reply(changed);
            error(create(), 409, "INTEGRATION_RECHECK_REQUIRED");
        }
        assertThat(app.calls()).isEqualTo(before + 4);
        assertThat(send(get(integration), 200)).isEqualTo(snapshot);
        assertThat(send(post(integration + "/check").content("{\"version\":2}"), 200)
                .get("status").asString()).isEqualTo("FAILED");
        error(post(reservations).param("version", "3").content(CREATE), 409, "INTEGRATION_NOT_CONNECTED");
        assertThat(app.calls()).isEqualTo(before + 5);
    }

    @Test
    void refusesUnrelatedOrMalformedResults() throws Exception {
        connect();
        for (String body : List.of("null", reservation.replace("\"R-01\"", "\"R-02\""),
                reservation.replace("\"projectId\":" + project, "\"projectId\":0"),
                reservation.replace("alice", "bob"), reservation.replace("CONFIRMED", "PENDING"),
                reservation.replace("\"CONFIRMED\"", "0"), reservation.replace("09:00", "12:00"),
                reservation.replace("{", "{\"customerId\":\"alice\","), reservation + " {}",
                reservation.replace("{", "{\"detail\":\"private-details\","))) {
            reply(200, body);
            error(find(), 502, "INVALID_APPLICATION_RESPONSE");
        }
        for (String body : List.of(reservation.replace("req_1", "req_2"), reservation.replace("S001", "S002"),
                reservation.replace("09:00", "09:01"), reservation.replace("CONFIRMED", "CANCELLED"))) {
            reply(201, body);
            error(create(), 502, "INVALID_APPLICATION_RESPONSE");
        }
        reply(200, reservation);
        error(cancel(), 502, "INVALID_APPLICATION_RESPONSE");
        for (String body : List.of(available.replace("S001", "bad.id"), available.replace("09:00", "08:00"),
                available.replace("\"S001\"", "null"), available.replace("\"S001\"", "\"S001\",\"S001\""),
                available.replace("\"S001\"", "123"))) {
            reply(200, body);
            error(seats(), 502, "INVALID_APPLICATION_RESPONSE");
        }
        reply(200, available.replace("\"S001\"", ""));
        assertThat(send(seats(), 200).get("availableSeatIds").size()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
            "create,404,SEAT_NOT_FOUND", "create,409,SEAT_CONFLICT", "create,409,REQUEST_ID_CONFLICT",
            "create,422,OUTSIDE_BOOKING_WINDOW", "seats,422,OUTSIDE_BUSINESS_HOURS",
            "find,404,RESERVATION_NOT_FOUND", "cancel,404,RESERVATION_NOT_FOUND", "cancel,422,CANCELLATION_TOO_LATE"
    })
    void recognizesOnlyTheExpectedBusinessFailures(String action, int status, String code) throws Exception {
        connect();
        reply(status, json.writeValueAsString(Map.of("code", code)));
        var request = switch (action) {
            case "seats" -> seats();
            case "create" -> create();
            case "find" -> find();
            case "cancel" -> cancel();
            default -> throw new IllegalStateException();
        };
        error(request, status, code);
    }

    @Test
    void doesNotRetryWritesOrExposeLearnerExceptions() throws Exception {
        connect();
        int before = app.calls();
        reply(500, "private-details");
        error(create(), 502, "APPLICATION_UNAVAILABLE");
        assertThat(app.calls()).isEqualTo(before + 2);
        reply(409, "{\"code\":\"SEAT_CONFLICT\",\"message\":\"private-details\"}");
        error(create(), 502, "INVALID_APPLICATION_RESPONSE");
        reply(409, "{\"code\":\"SEAT_CONFLICT\"}");
        error(cancel(), 502, "INVALID_APPLICATION_RESPONSE");
        reply(404, "{\"code\":\"SEAT_CONFLICT\"}");
        error(create(), 502, "INVALID_APPLICATION_RESPONSE");
        reply(409, "{\"code\":\"private-details\"}");
        error(create(), 502, "INVALID_APPLICATION_RESPONSE");
        reply(302, "private-details");
        error(create(), 502, "INVALID_APPLICATION_RESPONSE");
        reply(200, "a".repeat(16 * 1024 + 1));
        error(find(), 502, "INVALID_APPLICATION_RESPONSE");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deadlineCoversPreflightAndTheBusinessResponseWithoutRetrying(boolean preflight) throws Exception {
        var snapshot = connect();
        int before = app.calls();
        var release = new CountDownLatch(1);
        HttpHandler slow = exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(preflight ? 200 : 201, 0);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            try {
                release.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        };
        if (preflight) {
            app.handle(slow);
        } else {
            handleAction(slow);
        }
        try {
            var failure = send(create(), 504);
            assertThat(failure.get("code").asString()).isEqualTo("APPLICATION_TIMEOUT");
            assertThat(failure.get("message").asString()).contains(preflight ? "未发起业务请求" : "写入结果可能未知");
            assertThat(app.calls()).isEqualTo(before + (preflight ? 1 : 2));
            assertThat(send(get(integration), 200)).isEqualTo(snapshot);
        } finally {
            release.countDown();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anUnbindDuringPreflightPreventsTheWriteAndALateBusinessReplyIsDiscarded(boolean preflight) throws Exception {
        connect();
        int before = app.calls();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        HttpHandler blocked = exchange -> {
            entered.countDown();
            try {
                release.await(8, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            MockLearnerApp.send(exchange, preflight ? 200 : 201, "application/json", preflight ? MANIFEST : reservation);
        };
        if (preflight) {
            app.handle(blocked);
        } else {
            handleAction(blocked);
        }
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = executor.submit(() -> send(create(), 409));
            try {
                assertThat(entered.await(4, TimeUnit.SECONDS)).isTrue();
                send(delete(integration).param("version", "2"), 200);
            } finally {
                release.countDown();
            }
            var error = pending.get(6, TimeUnit.SECONDS);
            assertThat(error.get("code").asString()).isEqualTo("INTEGRATION_VERSION_CONFLICT");
            assertThat(app.calls()).isEqualTo(before + (preflight ? 1 : 2));
            assertThat(send(get(integration), 200).get("status").asString()).isEqualTo("UNBOUND");
        }
    }

    private void bind() throws Exception {
        send(put(integration).content(json.writeValueAsBytes(Map.of("version", 0, "baseUrl", app.url()))), 200);
    }

    private JsonNode check() throws Exception {
        var checked = send(post(integration + "/check").content("{\"version\":1}"), 200);
        assertThat(checked.get("status").asString()).isEqualTo("CONNECTED");
        return checked;
    }

    private JsonNode connect() throws Exception {
        bind();
        return check();
    }

    private void handleAction(HttpHandler handler) {
        app.handle(exchange -> {
            if ("/dev-arena/v1/manifest".equals(exchange.getRequestURI().toString())) {
                MockLearnerApp.send(exchange, 200, "application/json", MANIFEST);
            } else {
                handler.handle(exchange);
            }
        });
    }

    private void reply(int status, String response) {
        handleAction(exchange -> {
            var uri = exchange.getRequestURI();
            var headers = exchange.getRequestHeaders();
            received = new Request(exchange.getRequestMethod() + " " + uri.getRawPath(), uri.getRawQuery(),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    headers.getFirst("X-DevArena-Project-Id"), headers.getFirst("Content-Type"),
                    headers.containsKey("Cookie") || headers.containsKey("Authorization"));
            MockLearnerApp.send(exchange, status, "application/json", response);
        });
    }

    private record Request(String path, String query, String body, String project, String type, boolean forwarded) {
    }

    private MockHttpServletRequestBuilder create() {
        return post(reservations).param("version", "2").content(CREATE);
    }

    private MockHttpServletRequestBuilder seats() {
        return get(room + "/seats/available").param("version", "2").param("date", "2030-06-02")
                .param("startTime", "09:00").param("endTime", "10:00");
    }

    private MockHttpServletRequestBuilder find() {
        return get(reservations + "/R-01").param("version", "2").param("customerId", "alice");
    }

    private MockHttpServletRequestBuilder cancel() {
        return post(reservations + "/R-01/cancel").param("version", "2").content(OWNER);
    }

    private void error(MockHttpServletRequestBuilder request, int expected, String code) throws Exception {
        assertThat(send(request, expected).get("code").asString()).isEqualTo(code);
    }

    private JsonNode send(MockHttpServletRequestBuilder request, int expected) throws Exception {
        var result = mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andExpect(status().is(expected)).andReturn();
        var response = result.getResponse();
        if (expected == 200 && "GET".equals(result.getRequest().getMethod())
                && result.getRequest().getRequestURI().startsWith(room + "/")) {
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        }
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("private-details");
        return json.readTree(response.getContentAsByteArray());
    }
}

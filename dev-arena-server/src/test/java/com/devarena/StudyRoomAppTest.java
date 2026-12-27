package com.devarena;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** 直接运行仓库提供的独立 Java 示例，固定上海时间验证边界，不依赖数据库或本机 8081 端口。 */
class StudyRoomAppTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DATE = "2030-06-01";
    private static final String CREATE = "/reservations";
    private static final String AVAILABLE = "/seats/available";
    private static final HttpClient HTTP = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private static SampleLearner sample;
    private static String base;

    @BeforeAll
    static void start() throws Exception {
        sample = SampleLearner.start(DATE + "T07:31");
        base = sample.manifest().resolve("/dev-arena/v1/study-room").toString();
        var manifest = HTTP.send(HttpRequest.newBuilder(sample.manifest()).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(JSON.readTree(manifest.body()).get("capabilities").size()).isEqualTo(5);
        assertThat(manifest.body()).contains("RESERVATION_NOTIFICATION");
    }

    @AfterAll
    static void stop() throws InterruptedException {
        HTTP.shutdownNow();
        if (sample != null) {
            sample.close();
        }
    }

    @ParameterizedTest
    @CsvSource({
            "2030-06-01,08:00,23:00,200,OK",
            "2030-06-08,10:00,11:00,200,OK",
            "2030-06-09,10:00,11:00,422,OUTSIDE_BOOKING_WINDOW",
            "2030-05-31,10:00,11:00,422,OUTSIDE_BOOKING_WINDOW",
            "2030-06-01,07:59,10:00,422,OUTSIDE_BUSINESS_HOURS",
            "2030-06-01,20:00,23:01,422,OUTSIDE_BUSINESS_HOURS",
            "2030-06-01,10:00,10:00,400,INVALID_REQUEST",
            "2030-06-01,11:00,10:00,400,INVALID_REQUEST",
            "2030-06-31,10:00,11:00,400,INVALID_REQUEST"
    })
    void enforcesLocalWindowAndOpeningHours(String date, String start, String end, int status, String code) throws Exception {
        var slot = Map.of("date", date, "startTime", start, "endTime", end);
        var result = send(1, "GET", AVAILABLE, slot, status);
        if (status == 200) {
            assertThat(result.get("availableSeatIds").size()).isEqualTo(120);
        } else {
            assertThat(result.get("code").asString()).isEqualTo(code);
            var booking = Map.of("requestId", "req", "seatId", "S001", "customerId", "a",
                    "date", date, "startTime", start, "endTime", end);
            assertThat(send(1, "POST", CREATE, booking, status).get("code").asString()).isEqualTo(code);
        }
    }

    @Test
    void overlappingIntervalsConflictButAdjacentOnesDoNot() throws Exception {
        var first = booking("first", "alice", "S001", "10:00", "12:00");
        var result = send(2, "POST", CREATE, first, 201);
        assertThat(send(2, "POST", CREATE, first, 200)).isEqualTo(result);
        var changed = booking("first", "alice", "S002", "10:00", "12:00");
        assertThat(send(2, "POST", CREATE, changed, 409).get("code").asString()).isEqualTo("REQUEST_ID_CONFLICT");
        for (String pair : List.of("10:00,12:00", "09:00,11:00", "11:00,13:00", "10:30,11:00", "08:00,13:00")) {
            var times = pair.split(",");
            var conflict = booking("second", "bob", "S001", times[0], times[1]);
            assertThat(send(2, "POST", CREATE, conflict, 409).get("code").asString()).isEqualTo("SEAT_CONFLICT");
        }
        send(2, "POST", CREATE, booking("early", "bob", "S001", "09:00", "10:00"), 201);
        send(2, "POST", CREATE, booking("late", "bob", "S001", "12:00", "13:00"), 201);
        send(2, "POST", CREATE, booking("other", "bob", "S002", "10:00", "12:00"), 201);
        var unknown = booking("none", "bob", "S121", "10:00", "12:00");
        assertThat(send(2, "POST", CREATE, unknown, 404).get("code").asString()).isEqualTo("SEAT_NOT_FOUND");
    }

    @Test
    void exactlyThirtyMinutesCanCancelAndReplaysNeverResurrectTheReservation() throws Exception {
        var first = booking("one", "alice", "S001", "08:01", "09:00");
        var created = send(3, "POST", CREATE, first, 201);
        String path = CREATE + "/" + created.get("reservationId").asString();
        var owner = Map.of("customerId", "alice");
        var stranger = Map.of("customerId", "bob");
        var slot = Map.of("date", DATE, "startTime", "08:01", "endTime", "09:00");
        assertThat(send(3, "GET", path, owner, 200)).isEqualTo(created);
        send(3, "POST", path + "/cancel", stranger, 404);
        send(3, "GET", path, stranger, 404);
        send(4, "GET", path, owner, 404);
        assertThat(send(3, "GET", AVAILABLE, slot, 200).get("availableSeatIds").size()).isEqualTo(119);
        assertThat(send(4, "GET", AVAILABLE, slot, 200).get("availableSeatIds").size()).isEqualTo(120);
        send(4, "POST", CREATE, first, 201);
        var cancelled = send(3, "POST", path + "/cancel", owner, 200);
        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(send(3, "POST", path + "/cancel", owner, 200)).isEqualTo(cancelled);
        assertThat(send(3, "POST", CREATE, first, 200)).isEqualTo(cancelled);
        assertThat(send(3, "GET", path, owner, 200)).isEqualTo(cancelled);
        assertThat(send(3, "GET", AVAILABLE, slot, 200).get("availableSeatIds").size()).isEqualTo(120);
        send(3, "POST", CREATE, booking("two", "bob", "S001", "08:01", "09:00"), 201);
    }

    @Test
    void aMinuteTooLateKeepsTheBookingConfirmed() throws Exception {
        var created = send(6, "POST", CREATE, booking("late", "alice", "S011", "08:00", "09:00"), 201);
        String path = CREATE + "/" + created.get("reservationId").asString();
        var owner = Map.of("customerId", "alice");
        var error = send(6, "POST", path + "/cancel", owner, 422);
        assertThat(error.get("code").asString()).isEqualTo("CANCELLATION_TOO_LATE");
        assertThat(send(6, "GET", path, owner, 200)).isEqualTo(created);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyOneOfTwelveConcurrentRequestsCreatesABooking(boolean sameRequest) throws Exception {
        long project = sameRequest ? 7 : 5;
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var start = new CountDownLatch(1);
            var outcomes = new ArrayList<Future<HttpResponse<String>>>();
            for (int i = 0; i < 12; i++) {
                int customer = sameRequest ? 1 : i;
                var data = booking("req" + customer, "customer" + customer, "S120", "14:00", "15:00");
                outcomes.add(pool.submit(() -> {
                    start.await();
                    return request(project, "POST", CREATE, data);
                }));
            }
            start.countDown();
            var codes = new ArrayList<Integer>();
            var reservations = new ArrayList<JsonNode>();
            for (var outcome : outcomes) {
                var response = outcome.get(8, TimeUnit.SECONDS);
                codes.add(response.statusCode());
                var body = JSON.readTree(response.body());
                if (response.statusCode() == 409) {
                    assertThat(body.get("code").asString()).isEqualTo("SEAT_CONFLICT");
                } else {
                    reservations.add(body);
                }
            }
            assertThat(codes).containsOnly(201, sameRequest ? 200 : 409).containsOnlyOnce(201);
            assertThat(reservations).hasSize(sameRequest ? 12 : 1).containsOnly(reservations.getFirst());
        }
    }

    @Test
    void requiresAProjectAndUnambiguousFormFields() throws Exception {
        String form = "requestId=r&customerId=alice&seatId=S003&date=" + DATE + "&startTime=10:00&endTime=11:00";
        var post = HttpRequest.newBuilder(URI.create(base + CREATE)).timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form));
        assertInvalid(post.build());
        post.header("X-DevArena-Project-Id", "8");
        for (String extra : List.of("&seatId=S004", "&projectId=1", "&customerId=alice", "&x=" + "a".repeat(2048))) {
            assertInvalid(post.POST(HttpRequest.BodyPublishers.ofString(form + extra)).build());
        }
        assertInvalid(post.setHeader("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(form)).build());
        send(8, "POST", CREATE, booking("r", "alice", "S003", "10:00", "11:00"), 201);
    }

    @Test
    void notifiesOnlyOnceForANewReservationAndDoesNotFollowRedirects() throws Exception {
        var calls = new LinkedBlockingQueue<List<String>>();
        try (var callback = new MockLearnerApp(); var learner = SampleLearner.start(DATE + "T07:31", callback.port())) {
            callback.handle(exchange -> {
                calls.add(List.of(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders().getFirst("X-DevArena-Notification-Token"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                exchange.getResponseHeaders().set("Location", callback.url() + "/other");
                exchange.sendResponseHeaders(307, -1);
            });
            String form = "requestId=n1&customerId=alice&seatId=S003&date=" + DATE + "&startTime=10:00&endTime=11:00";
            var create = HttpRequest.newBuilder(learner.manifest().resolve("/dev-arena/v1/study-room/reservations"))
                    .timeout(Duration.ofSeconds(5)).header("X-DevArena-Project-Id", "8")
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form));
            String key = UUID.randomUUID().toString();
            String header = "X-DevArena-Notification-Token";
            assertInvalid(create.copy().header(header, "bad").build());
            assertInvalid(create.copy().header(header, key).header(header, key).build());
            var request = create.header(header, key).build();
            var created = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(created.statusCode()).isEqualTo(201);
            assertThat(calls.poll(3, TimeUnit.SECONDS)).containsExactly("POST", "/dev-arena/v1/mock/notifications",
                    key, created.body());
            var replay = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(replay.statusCode()).isEqualTo(200);
            assertThat(replay.body()).isEqualTo(created.body());
            var conflict = create.POST(HttpRequest.BodyPublishers.ofString(form.replace("n1", "n2"))).build();
            assertThat(HTTP.send(conflict, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(409);
            assertThat(calls.poll(300, TimeUnit.MILLISECONDS)).isNull();
            assertThat(callback.calls()).isOne();
        }
    }

    private void assertInvalid(HttpRequest request) throws Exception {
        var reply = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(reply.statusCode()).isEqualTo(400);
        assertThat(JSON.readTree(reply.body()).get("code").asString()).isEqualTo("INVALID_REQUEST");
    }

    private static Map<String, String> booking(String requestId, String customerId, String seat, String start, String end) {
        return Map.of("requestId", requestId, "customerId", customerId, "seatId", seat,
                "date", DATE, "startTime", start, "endTime", end);
    }

    private JsonNode send(long project, String method, String path, Map<String, String> values, int status) throws Exception {
        var reply = request(project, method, path, values);
        assertThat(reply.statusCode()).as(reply.body()).isEqualTo(status);
        return JSON.readTree(reply.body());
    }

    private HttpResponse<String> request(long project, String method, String path, Map<String, String> values)
            throws IOException, InterruptedException {
        String data = values.entrySet().stream().map(entry -> entry.getKey() + "="
                + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        var request = HttpRequest.newBuilder().timeout(Duration.ofSeconds(5))
                .header("X-DevArena-Project-Id", Long.toString(project));
        if ("POST".equals(method)) {
            request.uri(URI.create(base + path)).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(data));
        } else {
            request.uri(URI.create(base + path + "?" + data)).GET();
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}

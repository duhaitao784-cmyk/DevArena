package com.devarena.studyroom;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudyRoomHttpTest {

    private static final String ROOM = "/study-room";
    private static final String CREATE = ROOM + "/reservations";
    private static final String SLOT = "date=2030-06-02&startTime=09%3A00&endTime=10%3A00";
    private static final String BOOKING = "requestId=r1&customerId=alice&seatId=S001&" + SLOT;
    private static final HttpClient CLIENT = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final CompletableFuture<Notice> NOTICE = new CompletableFuture<>();
    private static final CompletableFuture<Void> ACK = new CompletableFuture<>();
    private static HttpServer receiver;

    @LocalServerPort
    int port;

    @TestConfiguration
    static class StoreTime {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(Instant.parse("2030-06-01T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
        }
    }

    record Notice(String token, JsonNode body) {
    }

    @DynamicPropertySource
    static void startReceiver(DynamicPropertyRegistry properties) throws Exception {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext("/dev-arena/v1/mock/notifications", exchange -> {
            try (exchange) {
                NOTICE.complete(new Notice(exchange.getRequestHeaders().getFirst(NotificationSender.HEADER),
                        JSON.readTree(exchange.getRequestBody().readAllBytes())));
                ACK.orTimeout(10, TimeUnit.SECONDS).join();
                exchange.sendResponseHeaders(200, -1);
            }
        });
        receiver.start();
        properties.add("learner.notification-port", () -> receiver.getAddress().getPort());
    }

    @AfterAll
    static void stopReceiver() {
        ACK.complete(null);
        if (receiver != null) {
            receiver.stop(0);
        }
    }

    @Test
    void manifestDoesNotRequireAProject() throws Exception {
        var info = send(request("/manifest", null), 200);
        assertThat(info.get("protocolVersion").asInt()).isEqualTo(1);
        assertThat(info.get("scenarioId").asString()).isEqualTo("study-room");
        assertThat(info.get("scenarioRevision").asInt()).isEqualTo(2);
        assertThat(info.get("status").asString()).isEqualTo("UP");
        assertThat(info.get("capabilities")).hasSize(5);
        assertThat(info.get("applicationVersion").asString()).isEqualTo("1.3.4");
        var selfTest = info.get("bookingWindow");
        assertThat(selfTest.get("suiteVersion").asString()).isEqualTo("2");
        assertThat(selfTest.get("maxDaysAhead").asInt()).isEqualTo(BookingRules.MAX_DAYS_AHEAD).isBetween(1, 30);
        assertThat(selfTest.get("results").has("FIRST_OUTSIDE")).isTrue();
        assertThat(selfTest.get("buildId").asString()).matches("[a-f0-9]{16}");
        assertThat(selfTest.get("results").size()).isEqualTo(8);
        assertThat(selfTest.get("existingOrders")).hasSize(30);
        assertThat(selfTest.at("/existingOrders/7").asString()).isEqualTo("PASSED");
        assertThat(selfTest.at("/existingOrders/10").asString()).isEqualTo("PASSED");
        assertThat(send(request("/manifest", null), 200).get("bookingWindow")).isEqualTo(selfTest);
        assertThat(BookingWindowSelfTest.run().buildId()).isEqualTo(selfTest.get("buildId").asString());
    }

    @Test
    void replayIsolationAndCancellation() throws Exception {
        var created = send(post(CREATE, "42", BOOKING), 201);
        assertThat(created.size()).isEqualTo(9);
        assertThat(created.get("projectId").asLong()).isEqualTo(42L);
        assertThat(created.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(created.get("startTime").asString()).isEqualTo("09:00");
        assertThat(send(post(CREATE, "42", BOOKING), 200)).isEqualTo(created);
        String item = CREATE + "/" + created.get("reservationId").asString();
        assertThat(send(request(item + "?customerId=alice", "42"), 200)).isEqualTo(created);
        error(request(item + "?customerId=bob", "42"), 404, "RESERVATION_NOT_FOUND");
        error(post(item + "/cancel", "43", "customerId=alice"), 404, "RESERVATION_NOT_FOUND");
        assertThat(send(post(CREATE, "43", BOOKING), 201).get("reservationId"))
                .isNotEqualTo(created.get("reservationId"));
        var cancelled = send(post(item + "/cancel", "42", "customerId=alice"), 200);
        assertThat(cancelled.get("status").asString()).isEqualTo("CANCELLED");
        assertThat(send(post(item + "/cancel", "42", "customerId=alice"), 200)).isEqualTo(cancelled);
        assertThat(send(post(CREATE, "42", BOOKING), 200)).isEqualTo(cancelled);
    }

    @Test
    void reservationIsVisibleBeforeTheNotificationIsAcknowledged() throws Exception {
        String token = UUID.randomUUID().toString();
        try {
            var created = send(post(CREATE, "51", BOOKING).header(NotificationSender.HEADER, token), 201);
            assertThat(NOTICE.get(5, TimeUnit.SECONDS)).isEqualTo(new Notice(token, created));
            var path = CREATE + "/" + created.get("reservationId").asString() + "?customerId=alice";
            assertThat(send(request(path, "51"), 200)).isEqualTo(created);
            assertThat(ACK).isNotDone();
        } finally {
            ACK.complete(null);
        }
    }

    @Test
    void errorsUseOnlyTheContractCode() throws Exception {
        String seats = ROOM + "/seats/available?" + SLOT;
        assertThat(send(request(seats, "53"), 200).get("availableSeatIds")).hasSize(120);
        error(request(seats.replace("09%3A00", "07%3A00"), "53"), 422, "OUTSIDE_BUSINESS_HOURS");
        error(post(CREATE, "53", BOOKING.replace("S001", "S999")), 404, "SEAT_NOT_FOUND");
        error(post(CREATE, "53", BOOKING).header(NotificationSender.HEADER, "invalid"), 400, "INVALID_REQUEST");
        send(post(CREATE, "53", BOOKING), 201);
        error(post(CREATE, "53", BOOKING.replace("alice", "bob")), 409, "REQUEST_ID_CONFLICT");
        error(post(CREATE, "53", BOOKING.replace("r1", "r2")), 409, "SEAT_CONFLICT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "0", "-1", "01", "1,2", "9223372036854775808"})
    void rejectsMissingOrInvalidProject(String project) throws Exception {
        error(post(CREATE, project.isEmpty() ? null : project, BOOKING), 400, "INVALID_REQUEST");
    }

    @Test
    void rejectsAmbiguousOrMalformedInput() throws Exception {
        error(post(CREATE, "60", BOOKING + "&customerId=bob"), 400, "INVALID_REQUEST");
        error(post(CREATE + "?requestId=r2", "60", BOOKING), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING + "&extra=1"), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING).header("X-DevArena-Project-Id", "61"), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING.replace("r1", "a.b")), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING.replace("06-02", "02-30")), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING.replace("09%3A00", "9%3A00")), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING.replace("09%3A00", "10%3A00")), 400, "INVALID_REQUEST");
        error(post(CREATE, "60", BOOKING).setHeader("Content-Type", "application/json"), 400, "INVALID_REQUEST");
    }

    private HttpRequest.Builder request(String path, String project) {
        var uri = URI.create("http://127.0.0.1:" + port + "/dev-arena/v1" + path);
        var builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5));
        return project == null ? builder : builder.header("X-DevArena-Project-Id", project);
    }

    private HttpRequest.Builder post(String path, String project, String form) {
        return request(path, project).header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(form));
    }

    private JsonNode send(HttpRequest.Builder request, int status) throws Exception {
        var reply = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(reply.statusCode()).as(reply.body()).isEqualTo(status);
        assertThat(reply.headers().firstValue("Content-Type")).hasValueSatisfying(t -> assertThat(t).startsWith("application/json"));
        return JSON.readTree(reply.body());
    }

    private void error(HttpRequest.Builder request, int status, String code) throws Exception {
        var body = send(request, status);
        assertThat(body.size()).isOne();
        assertThat(body.get("code").asString()).isEqualTo(code);
    }
}

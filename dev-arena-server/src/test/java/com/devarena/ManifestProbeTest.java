package com.devarena;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.IntegrationProperties;
import com.devarena.integration.model.CheckFailure;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.integration.service.LearnerHttpClient;
import com.devarena.integration.service.ManifestProbe;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static com.devarena.MockLearnerApp.MANIFEST;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManifestProbeTest {

    private static final IntegrationContract CONTRACT = IntegrationContract.forScenario("study-room", 2);
    private static final IntegrationProperties SETTINGS = new IntegrationProperties(Set.of(8081, 9090), 2000);

    @Test
    void convertsOnlyAnExplicitLocalAddressIntoAnAllowedPort() {
        assertThat(SETTINGS.parsePort("http://localhost:8081/")).isEqualTo(8081);
        assertThat(SETTINGS.parsePort("http://127.0.0.1:9090")).isEqualTo(9090);
        try (var client = new LearnerHttpClient(SETTINGS)) {
            var probe = new ManifestProbe(client);
            assertThatThrownBy(() -> probe.check(8082, CONTRACT)).isInstanceOfSatisfying(ApiException.class,
                    ex -> assertThat(ex.error().code()).isEqualTo("INTEGRATION_PORT_NOT_ALLOWED"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://localhost:8081", "http://localhost", "http://localhost:8082",
            "http://127.0.0.1:8081/test", "http://127.0.0.1:8081?x=1", "http://127.0.0.1:8081#section",
            "http://name@localhost:8081", "http://example.invalid:8081", "http://0.0.0.0:8081", "file:///data",
            "http://localhost:65536", "http://localhost:08081", "http://localhost:8081\n"})
    void rejectsUnlistedOriginsAndExtraComponentsBeforeSendingAnything(String url) {
        assertThatThrownBy(() -> SETTINGS.parsePort(url)).isInstanceOf(ApiException.class);
    }

    @Test
    void checksTheFixedReadOnlyEndpointAndDoesNotFollowRedirects() throws IOException {
        try (var app = new MockLearnerApp(); var client = client(app, 2000)) {
            var probe = new ManifestProbe(client);
            var request = new AtomicReference<List<String>>();
            app.handle(exchange -> {
                var headers = exchange.getRequestHeaders();
                request.set(List.of(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        headers.getFirst("Accept"), String.valueOf(headers.containsKey("Authorization")),
                        String.valueOf(headers.containsKey("Cookie"))));
                MockLearnerApp.send(exchange, 200, "application/json; charset=UTF-8", MANIFEST);
            });
            var result = probe.check(app.port(), CONTRACT);
            assertThat(result.errorCode()).isNull();
            assertThat(result.manifest().capabilities()).containsExactly("QUERY_RESERVATION");
            assertThat(request.get()).containsExactly("GET", "/dev-arena/v1/manifest", "application/json", "false", "false");
            app.handle(exchange -> {
                exchange.getResponseHeaders().add("Location", app.url() + "/other");
                exchange.sendResponseHeaders(302, -1);
            });
            assertThat(probe.check(app.port(), CONTRACT).errorCode()).isEqualTo(CheckFailure.REDIRECT_REJECTED);
            assertThat(app.calls()).isEqualTo(2);
        }
    }

    @Test
    void distinguishesHttpErrorsContentTypesAndChunkedSizeLimits() throws IOException {
        try (var app = new MockLearnerApp(); var client = client(app, 2000)) {
            var probe = new ManifestProbe(client);
            app.handle(exchange -> MockLearnerApp.send(exchange, 404, "application/json", "private-details"));
            assertThat(probe.check(app.port(), CONTRACT).errorCode()).isEqualTo(CheckFailure.HTTP_ERROR);
            app.handle(exchange -> MockLearnerApp.send(exchange, 200, "text/plain", MANIFEST));
            assertThat(probe.check(app.port(), CONTRACT).errorCode()).isEqualTo(CheckFailure.INVALID_CONTENT_TYPE);
            String full = MANIFEST + " ".repeat(16384 - MANIFEST.length());
            app.reply(full);
            assertThat(probe.check(app.port(), CONTRACT).errorCode()).isNull();
            app.reply(full + " ");
            var oversized = probe.check(app.port(), CONTRACT);
            assertThat(oversized.errorCode()).isEqualTo(CheckFailure.MANIFEST_TOO_LARGE);
            assertThat(oversized.manifest()).isNull();
            app.handle(exchange -> {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, 16385);
            });
            assertThat(probe.check(app.port(), CONTRACT).errorCode()).isEqualTo(CheckFailure.MANIFEST_TOO_LARGE);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void deadlineCoversBothHeadersAndUnfinishedBodies(boolean startResponse) throws IOException {
        var release = new CountDownLatch(1);
        try (var app = new MockLearnerApp(); var client = client(app, 500)) {
            var probe = new ManifestProbe(client);
            app.handle(exchange -> {
                if (startResponse) {
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, 0);
                    exchange.getResponseBody().write('{');
                    exchange.getResponseBody().flush();
                }
                try {
                    release.await(6, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            long start = System.nanoTime();
            assertThat(probe.check(app.port(), CONTRACT).errorCode()).isEqualTo(CheckFailure.CHECK_TIMEOUT);
            assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(4000);
            assertThat(app.calls()).isOne();
        } finally {
            release.countDown();
        }
    }

    @ParameterizedTest
    @MethodSource("invalidManifests")
    void rejectsMalformedOrIncompatibleDeclarations(String body, CheckFailure expected) throws IOException {
        try (var app = new MockLearnerApp(); var client = client(app, 2000)) {
            var probe = new ManifestProbe(client);
            app.reply(body);
            var result = probe.check(app.port(), CONTRACT);
            assertThat(result.errorCode()).isEqualTo(expected);
            assertThat(result.manifest()).isNull();
        }
    }

    static Stream<Arguments> invalidManifests() {
        var invalid = CheckFailure.INVALID_MANIFEST;
        var practice = MANIFEST.replace("{", "{" + MockLearnerApp.WINDOW);
        return Stream.of(
                Arguments.of(practice.replace("\"suiteVersion\":\"1\"", "\"suiteVersion\":\"2\""), invalid),
                Arguments.of(practice.replace("\"suiteVersion\":\"1\"", "\"suiteVersion\":1"), invalid),
                Arguments.of(practice.replace("\"suiteVersion\":\"1\"", "\"suiteVersion\":\"1\",\"extra\":true"), invalid),
                Arguments.of(practice.replace("0123456789abcdef", "invalid"), invalid),
                Arguments.of(practice.replace("YESTERDAY", "UNKNOWN"), invalid),
                Arguments.of(practice.replace("ERROR", "SKIPPED"), invalid),
                Arguments.of(practice.replace("\"NOW\":\"PASSED\",", ""), invalid),
                Arguments.of(practice.replace("PAST_TODAY", "YESTERDAY"), invalid),
                Arguments.of(practice.replace("\"FAILED\"", "null"), invalid),
                Arguments.of(practice.replace("study-room", "tea-shop"), invalid),
                Arguments.of(MANIFEST.replace("\"protocolVersion\":1,", ""), invalid),
                Arguments.of(MANIFEST.replace("\"scenarioRevision\":2,", ""), invalid),
                Arguments.of(MANIFEST.replace("\"status\":\"UP\",", ""), invalid),
                Arguments.of(MANIFEST.replace("\"applicationVersion\":\"1.0.0\",", ""), invalid),
                Arguments.of(MANIFEST.replace("\"scenarioId\":\"study-room\",", ""), invalid),
                Arguments.of(MANIFEST.replace(",\"capabilities\":[\"QUERY_RESERVATION\"]", ""), invalid),
                Arguments.of("null", invalid), Arguments.of("{}", invalid), Arguments.of("broken", invalid),
                Arguments.of(MANIFEST + " {}", invalid),
                Arguments.of(MANIFEST.replace("{", "{\"status\":\"DOWN\","), invalid),
                Arguments.of(MANIFEST.replace("{", "{\"secret\":\"private\","), invalid),
                Arguments.of(MANIFEST.replace("\"1.0.0\"", "123"), invalid),
                Arguments.of(MANIFEST.replace("\"study-room\"", "null"), invalid),
                Arguments.of(MANIFEST.replace("1.0.0", "bad version"), invalid),
                Arguments.of(MANIFEST.replace(":2,", ":2.5,"), invalid),
                Arguments.of(MANIFEST.replace(":2,", ":\"2\","), invalid),
                Arguments.of(MANIFEST.replace("\"UP\"", "0"), invalid),
                Arguments.of(MANIFEST.replace("\"QUERY_RESERVATION\"", "null"), invalid),
                Arguments.of(MANIFEST.replace(":1,", ":2,"), CheckFailure.PROTOCOL_MISMATCH),
                Arguments.of(MANIFEST.replace(":2,", ":1,"), CheckFailure.REVISION_MISMATCH),
                Arguments.of(MANIFEST.replace("study-room", "tea-shop"), CheckFailure.SCENARIO_MISMATCH),
                Arguments.of(MANIFEST.replace("UP", "DOWN"), CheckFailure.APPLICATION_NOT_READY),
                Arguments.of(MANIFEST.replace("QUERY_RESERVATION", "CREATE_ORDER"), CheckFailure.INVALID_CAPABILITIES),
                Arguments.of(MANIFEST.replace("[", "[\"QUERY_RESERVATION\","), CheckFailure.INVALID_CAPABILITIES));
    }

    private static LearnerHttpClient client(MockLearnerApp app, int timeout) {
        return new LearnerHttpClient(new IntegrationProperties(Set.of(app.port()), timeout));
    }
}

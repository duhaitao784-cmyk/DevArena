package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.List;

import com.devarena.execution.ExecutionMonitor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.session.SessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room",
        "DEVARENA_CORS_ALLOWED_ORIGINS=http://localhost:5173,http://127.0.0.1:5173"})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class WebContractTest {

    private static final String ORIGIN = "http://localhost:5173";
    private static final String CHAT = "/api/v1/chat";
    private static final String STREAM = CHAT + "/stream";
    private static final String BODY = """
            {"sessionId":"web-first","firstTurnOnly":true,"message":"现在如何预约？"}
            """;

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    SessionService sessions;

    @Test
    void preflightHandlesOnlyThePublicApiWithoutStartingAnInterview() throws Exception {
        for (String origin : List.of(ORIGIN, "http://127.0.0.1:5173")) {
            var response = mvc.perform(options(STREAM).header(HttpHeaders.ORIGIN, origin)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type, accept"))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
                    .andExpect(header().doesNotExist(ExecutionMonitor.HEADER))
                    .andExpect(content().string("")).andReturn().getResponse();
            assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS))
                    .contains("GET", "POST", "PUT", "PATCH", "DELETE").doesNotContain("*");
            assertThat(response.getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS))
                    .containsIgnoringCase("content-type").containsIgnoringCase("accept");
            assertThat(response.getHeaders(HttpHeaders.VARY)).contains(HttpHeaders.ORIGIN);
        }
        mvc.perform(options("/dev-arena/v1/mock/notifications").header(HttpHeaders.ORIGIN, ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "http://localhost:5174", "https://localhost:5173", "https://example.org",
            "http://localhost.example.org:5173", "http://127.0.0.1:3000"})
    void rejectsOtherOriginsBeforeSessionBinding(String origin) throws Exception {
        var result = mvc.perform(post(CHAT).header(HttpHeaders.ORIGIN, origin)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"sessionId":"denied","message":"不要保存这个问题"}
                                """))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        assertError(result, 403, "CORS_REJECTED");
        assertThat(sessions.findById("denied")).isNull();
    }

    @Test
    void rejectsDisallowedPreflightMethodsAndMixedHeaders() throws Exception {
        for (String pair : List.of("TRACE:content-type", "POST:authorization", "POST:content-type, x-unknown")) {
            var value = pair.split(":");
            var result = mvc.perform(options(CHAT).header(HttpHeaders.ORIGIN, ORIGIN)
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, value[0])
                            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, value[1]))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
            assertError(result, 403, "CORS_REJECTED");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/absent", "/api/v1/projects", "/api/v1/scenarios/study-room/absent"})
    void missingRoutesAreJsonEvenWhenOnlyHtmlOrEventsWereRequested(String path) throws Exception {
        for (var type : List.of(MediaType.TEXT_HTML, MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)) {
            var result = mvc.perform(get(path).accept(type).header(HttpHeaders.ORIGIN, ORIGIN));
            assertError(result, 404, "ENDPOINT_NOT_FOUND");
            result.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN));
        }
    }

    @Test
    void mapsMethodAndMediaErrorsWithoutLosingHttpHintsOrStartingAChat() throws Exception {
        var method = mvc.perform(get(STREAM).accept(MediaType.TEXT_EVENT_STREAM).header(HttpHeaders.ORIGIN, ORIGIN));
        assertError(method, 405, "METHOD_NOT_ALLOWED");
        method.andExpect(header().string(HttpHeaders.ALLOW, "POST"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN));

        var media = mvc.perform(post(STREAM).contentType(MediaType.TEXT_PLAIN).accept(MediaType.TEXT_EVENT_STREAM)
                .content("private-body").header(HttpHeaders.ORIGIN, ORIGIN));
        assertError(media, 415, "UNSUPPORTED_MEDIA_TYPE");
        assertThat(media.andReturn().getResponse().getHeader(HttpHeaders.ACCEPT)).contains("application/json");

        for (String path : List.of(CHAT, STREAM)) {
            var accept = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"message\":\"你好\",\"sessionId\":\"no-accept\"}")
                    .accept(MediaType.APPLICATION_XML).header(HttpHeaders.ORIGIN, ORIGIN));
            assertError(accept, 406, "NOT_ACCEPTABLE");
            accept.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN));
        }
        assertThat(sessions.findById("no-accept")).isNull();
    }

    @Test
    void negotiatesOnlyUsableResponseFormatsBeforeStartingWork() throws Exception {
        String body = """
                {"sessionId":"web-format","message":"如何预约？"}
                """;
        for (String accept : List.of("application/json;charset=UTF-16", "application/lesson+json;charset=ISO-8859-1",
                "application/json;q=0", "text/event-stream;charset=UTF-16", "text/event-stream;q=0")) {
            String path = accept.startsWith("text/") ? STREAM : CHAT;
            var result = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)
                    .header(HttpHeaders.ACCEPT, accept));
            assertError(result, 406, "NOT_ACCEPTABLE");
            assertThat(sessions.findById("web-format")).isNull();
        }
        mvc.perform(post(CHAT).contentType(MediaType.APPLICATION_JSON).content(body)
                        .header(HttpHeaders.ACCEPT, "application/json;charset=UTF-16, application/lesson+json;q=0.7"))
                .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("application/lesson+json"))
                .andExpect(jsonPath("$.sessionId").value("web-format"));
    }

    @Test
    void businessErrorsAndValidationRetainTheirCodesAndSameOriginStillWorks() throws Exception {
        assertError(mvc.perform(get("/api/v1/scenarios/no-such-scenario").header(HttpHeaders.ORIGIN, ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN)),
                404, "SCENARIO_NOT_FOUND");
        assertError(mvc.perform(post(STREAM).accept(MediaType.TEXT_EVENT_STREAM).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.ORIGIN, ORIGIN).content("{}"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN)),
                400, "INVALID_REQUEST");
        for (String origin : List.of("", "http://localhost")) {
            var request = get("/api/v1/scenarios");
            if (!origin.isEmpty()) {
                request.header(HttpHeaders.ORIGIN, origin);
            }
            mvc.perform(request).andExpect(status().isOk())
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        }
    }

    @Test
    void exposesBrowserHeadersOnSuccessAndOnSseErrorWithoutBufferingTheStream() throws Exception {
        for (boolean duplicate : List.of(false, true)) {
            var pending = mvc.perform(post(STREAM).accept(MediaType.TEXT_EVENT_STREAM)
                            .contentType(MediaType.APPLICATION_JSON).header(HttpHeaders.ORIGIN, ORIGIN).content(BODY))
                    .andExpect(request().asyncStarted()).andReturn();
            var result = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                    .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN))
                    .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS))
                    .andExpect(header().string("X-Session-Id", "web-first"))
                    .andExpect(header().exists(ExecutionMonitor.HEADER))
                    .andExpect(header().string("X-Accel-Buffering", "no"))
                    .andReturn().getResponse();
            assertThat(result.getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store", "no-transform");
            assertThat(result.getHeader(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS))
                    .contains("X-Session-Id", "X-Project-Id", "X-Execution-Id", "X-Report-Id", "Allow",
                            "Location", "Content-Disposition").doesNotContain("*", "Cookie");
            var events = result.getContentAsString(StandardCharsets.UTF_8);
            if (duplicate) {
                assertThat(events).containsOnlyOnce("event:error").contains("FIRST_TURN_ALREADY_COMMITTED")
                        .doesNotContain("event:delta", "event:done");
            } else {
                assertThat(events).containsSubsequence("event:delta", "event:done").doesNotContain("event:error");
            }
        }
    }

    private void assertError(ResultActions result, int expected, String code) throws Exception {
        var response = result.andExpect(status().is(expected)).andExpect(request().asyncNotStarted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(header().doesNotExist("X-Session-Id"))
                .andExpect(header().doesNotExist("X-Project-Id"))
                .andExpect(header().doesNotExist("X-Accel-Buffering"))
                .andExpect(header().doesNotExist(ExecutionMonitor.HEADER)).andReturn().getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        assertThat(body.propertyNames()).containsExactlyInAnyOrder("code", "message");
        assertThat(body.toString()).doesNotContain("private-body", "不要保存这个问题", "Exception", "org.springframework");
    }
}

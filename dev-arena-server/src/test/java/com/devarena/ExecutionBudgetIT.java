package com.devarena;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.service.ChatSessionService;
import com.devarena.conversation.service.ConversationService;
import com.devarena.execution.ExecutionMonitor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room",
        "devarena.execution.max-model-calls=2", "devarena.execution.max-tool-calls=2",
        "devarena.execution.max-total-tokens=32", "devarena.execution.max-output-tokens=20"})
@ActiveProfiles({"deepseek", "mysql"})
@AutoConfigureMockMvc
class ExecutionBudgetIT extends MySqlIntegrationTestSupport {

    private static final String WORKFLOW = "/api/v1/workflows/interview";
    private static final String EMPTY = "{\"requirements\":[]}";
    private static MockChatProvider provider;

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    ChatSessionService sessions;

    @Autowired
    ConversationService conversations;

    private ChatSession session;
    private String project;
    private final List<Integer> caps = new CopyOnWriteArrayList<>();

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) throws IOException {
        provider = new MockChatProvider("");
        registry.add("spring.ai.deepseek.chat.base-url", provider::baseUrl);
        registry.add("DEEPSEEK_API_KEY", () -> MockChatProvider.API_KEY);
        registry.add("DEEPSEEK_MODEL", () -> "local-test-model");
    }

    @AfterAll
    static void close() {
        provider.close();
    }

    @BeforeEach
    void newProject() {
        session = sessions.resolve(UUID.randomUUID().toString(), "study-room");
        project = "/api/v1/projects/" + session.projectId();
    }

    @Test
    void interviewShrinksTheAnalystCapAndRetryGetsAnIndependentBudget() throws Exception {
        provider.respondUsing(request -> {
            caps.add(request.get("max_tokens").asInt());
            if (caps.size() == 1) {
                return "预约最多可以提前 7 天。";
            }
            return caps.size() == 2 ? new MockChatProvider.Completion(EMPTY, 19, 2, "stop") : EMPTY;
        });
        var result = send(WORKFLOW, Map.of("sessionId", session.sessionId(), "message", "能提前几天？"), 200);
        assertThat(caps).containsExactly(20, 17);
        assertThat(result.body().get("analysisStatus").asString()).isEqualTo("FAILED");
        assertThat(result.body().at("/analysisError/code").asString()).isEqualTo("TOKEN_BUDGET_EXCEEDED");
        assertThat(result.detail().at("/execution/status").asString()).isEqualTo("PARTIAL");
        assertThat(result.detail().at("/execution/totalTokens").asInt()).isEqualTo(36);
        assertThat(result.detail().at("/steps/0/status").asString()).isEqualTo("SUCCEEDED");
        assertThat(result.detail().at("/steps/1/calls/0/errorCode").asString()).isEqualTo("TOKEN_BUDGET_EXCEEDED");
        assertThat(conversations.get(session.projectId(), session.sessionId()).getExtractedThrough()).isZero();

        var retry = send(project + "/requirements/extract", Map.of("sessionId", session.sessionId()), 200);
        assertThat(caps).containsExactly(20, 17, 20);
        assertThat(retry.body().get("extractedThrough").asInt()).isEqualTo(2);
        assertThat(retry.detail().at("/execution/status").asString()).isEqualTo("SUCCEEDED");
        assertThat(conversations.messages(session.projectId(), session.sessionId(), 0, 10)).hasSize(2);
    }

    @Test
    void exactTokenLimitKeepsTheAnswerWithoutStartingAnalysis() throws Exception {
        provider.respondUsing(request -> {
            caps.add(request.get("max_tokens").asInt());
            return new MockChatProvider.Completion("预约最多可以提前 7 天。", 28, 4, "stop");
        });
        var result = send(WORKFLOW, Map.of("sessionId", session.sessionId(), "message", "能提前几天？"), 200);
        assertThat(caps).containsExactly(20);
        assertThat(result.body().at("/analysisError/code").asString()).isEqualTo("TOKEN_BUDGET_EXCEEDED");
        assertThat(result.detail().at("/execution/status").asString()).isEqualTo("PARTIAL");
        assertThat(result.detail().at("/execution/modelCalls").asInt()).isOne();
        assertThat(result.detail().at("/steps/1/calls").isEmpty()).isTrue();
        assertThat(conversations.messages(session.projectId(), session.sessionId(), 0, 10)).hasSize(2);
    }

    @Test
    void doesNotRunAnotherLookupWithoutAModelCallLeftForTheAnswer() throws Exception {
        provider.respondUsing(request -> {
            caps.add(request.get("max_tokens").asInt());
            return List.of(tool("id-" + caps.size()));
        });
        var result = send(project + "/requirements/ask", Map.of("question", "查下预约规则"), 429);
        assertThat(caps).containsExactly(20, 17);
        assertThat(result.body().get("code").asString()).isEqualTo("MODEL_CALL_LIMIT");
        assertThat(result.detail().at("/execution/status").asString()).isEqualTo("FAILED");
        assertThat(result.detail().at("/execution/modelCalls").asInt()).isEqualTo(2);
        assertThat(result.detail().at("/execution/toolCalls").asInt()).isOne();
        assertThat(result.detail().at("/execution/totalTokens").asInt()).isEqualTo(30);
        assertThat(result.detail().at("/steps/0/calls").size()).isEqualTo(3);
        assertThat(result.detail().at("/limits/maxModelCalls").asInt()).isEqualTo(2);
        assertThat(result.detail().at("/limits/maxTotalTokens").asInt()).isEqualTo(32);
    }

    @Test
    void rejectsTheEntireToolGroupIfItWouldCrossTheConfiguredLimit() throws Exception {
        provider.respondUsing(request -> List.of(tool("a"), tool("b"), tool("c")));
        var result = send(project + "/requirements/ask", Map.of("question", "查下预约规则"), 502);
        assertThat(result.body().get("code").asString()).isEqualTo("TOOL_CALL_LIMIT");
        assertThat(result.detail().at("/limits/maxToolCalls").asInt()).isEqualTo(2);
        assertThat(result.detail().at("/execution/modelCalls").asInt()).isOne();
        assertThat(result.detail().at("/execution/toolCalls").asInt()).isZero();
    }

    @Test
    void anOverBudgetClientReplyNeverEntersTheDatabase() throws Exception {
        provider.respondUsing(request -> new MockChatProvider.Completion("未完成", 34, 2, "stop"));
        var result = send("/api/v1/chat", Map.of("sessionId", session.sessionId(), "message", "请介绍下自习室"), 429);
        assertThat(result.body().get("code").asString()).isEqualTo("TOKEN_BUDGET_EXCEEDED");
        assertThat(result.detail().at("/execution/totalTokens").asInt()).isEqualTo(36);
        assertThat(conversations.messages(session.projectId(), session.sessionId(), 0, 10)).isEmpty();
    }

    private Map<String, Object> tool(String id) {
        return Map.of("id", id, "type", "function", "function",
                Map.of("name", "searchRequirements", "arguments", "{}"));
    }

    private Result send(String path, Map<String, ?> body, int expected) throws Exception {
        var reply = mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)))
                .andExpect(status().is(expected)).andReturn().getResponse();
        var id = reply.getHeader(ExecutionMonitor.HEADER);
        var detail = mvc.perform(get(project + "/executions/" + id))
                .andExpect(status().isOk()).andReturn().getResponse();
        return new Result(json.readTree(reply.getContentAsByteArray()), json.readTree(detail.getContentAsByteArray()));
    }

    private record Result(JsonNode body, JsonNode detail) {
    }
}

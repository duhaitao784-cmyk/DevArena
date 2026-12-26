package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.devarena.agent.requirement.RequirementQuestionAnswerer;
import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.mapper.RequirementLookupMapper;
import com.devarena.requirement.model.RequirementSource;
import com.devarena.tool.core.ToolRegistry;
import com.devarena.tool.requirement.RequirementTools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 两个适配器都要覆盖工具的实际 HTTP 协议和上游错误脱敏。 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(locations = "classpath:execution-defaults.properties",
        properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
abstract class ChatProviderTest {

    @Autowired
    MockMvc mvc;

    abstract MockChatProvider provider();

    private static void assertOutputCap(JsonNode request, ChatModel model, int expected) {
        boolean deepseek = model instanceof DeepSeekChatModel;
        assertThat(request.get(deepseek ? "max_tokens" : "max_completion_tokens").asInt()).isEqualTo(expected);
        assertThat(request.has(deepseek ? "max_completion_tokens" : "max_tokens")).isFalse();
    }

    @Test
    void tracksUsageIncludingTheLastEmptyStreamChunk(@Autowired ChatModel model) throws Exception {
        String providerName = model instanceof DeepSeekChatModel ? "deepseek" : "openai";
        String body = """
                {"sessionId":"metered","message":"一共多少座位？"}
                """;
        var reply = mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse();
        assertOutputCap(provider().lastRequest(), model, 4096);
        var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(request().asyncStarted()).andReturn();
        var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse();
        assertOutputCap(provider().lastRequest(), model, 4096);
        assertThat(events.getContentAsString(StandardCharsets.UTF_8)).containsOnlyOnce("event:done");
        String chatId = reply.getHeader(ExecutionMonitor.HEADER);
        String streamId = events.getHeader(ExecutionMonitor.HEADER);
        assertThat(chatId).isNotBlank().isNotEqualTo(streamId);
        mvc.perform(get("/api/v1/executions/{id}", chatId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.execution.operation").value("CHAT"))
                .andExpect(jsonPath("$.execution.modelCalls").value(1))
                .andExpect(jsonPath("$.execution.reportedCalls").value(1))
                .andExpect(jsonPath("$.execution.totalTokens").value(15))
                .andExpect(jsonPath("$.steps[0].calls[0].name").value(providerName));
        mvc.perform(get("/api/v1/executions/{id}", streamId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.execution.operation").value("STREAM_CHAT"))
                .andExpect(jsonPath("$.execution.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.execution.modelCalls").value(1))
                .andExpect(jsonPath("$.execution.totalTokens").value(19))
                .andExpect(jsonPath("$.steps[0].calls[0].usage.inputTokens").value(13));
        mvc.perform(get("/api/v1/executions/summary?sessionId=metered"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionCount").value(2))
                .andExpect(jsonPath("$.succeededCount").value(2))
                .andExpect(jsonPath("$.modelCalls").value(2))
                .andExpect(jsonPath("$.reportedCalls").value(2))
                .andExpect(jsonPath("$.inputTokens").value(24))
                .andExpect(jsonPath("$.outputTokens").value(10))
                .andExpect(jsonPath("$.totalTokens").value(34));
    }

    @Test
    void sendsOnlyAllowedDefinitionsThenReturnsTheToolResultToTheModel(@Autowired ChatModel model) throws Exception {
        var lookup = mock(RequirementLookupMapper.class);
        var source = new RequirementSource(37, 2, Requirement.Status.CONFIRMED, Requirement.Kind.CONSTRAINT,
                "预约范围", "提前 7 天预约", true);
        when(lookup.search(835709L, "预约", true, 6, 0)).thenReturn(List.of(source));
        var registry = new ToolRegistry(List.of(new RequirementTools(lookup)));
        var answerer = new RequirementQuestionAnswerer(model, registry,
                new ClassPathResource("prompts/requirement-question.txt"));
        var calls = new CopyOnWriteArrayList<JsonNode>();
        provider().respondUsing(request -> {
            calls.add(request);
            if (calls.size() == 1) {
                return List.of(Map.of("id", "call-1", "type", "function", "function",
                        Map.of("name", "listConfirmedRequirements", "arguments", "{\"keyword\":\"预约\"}")));
            }
            return "{\"answer\":\"可以提前 7 天预约。\",\"sources\":[{\"id\":37,\"version\":2}]}";
        });
        try {
            var trace = new ExecutionTrace(Operation.ASK_REQUIREMENTS,
                    model instanceof DeepSeekChatModel ? "deepseek" : "openai", TestExecutions.LIMITS);
            var result = answerer.answer(835709L, "已经确认的预约规则有哪些？",
                    trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS));
            assertThat(result.answer()).isEqualTo("可以提前 7 天预约。");
            assertThat(result.sources()).containsExactly(source);
            assertThat(result.toolCalls()).hasSize(1);
            verify(lookup).search(835709L, "预约", true, 6, 0);
            assertThat(calls).hasSize(2);
            calls.forEach(request -> assertOutputCap(request, model, 4096));
            var first = calls.getFirst();
            assertThat(first.get("model").asString()).isEqualTo("local-test-model");
            if (model instanceof DeepSeekChatModel) {
                assertThat(first.at("/thinking/type").asString()).isEqualTo("disabled");
            }
            var names = new ArrayList<String>();
            for (var tool : first.get("tools")) {
                names.add(tool.at("/function/name").asString());
                assertThat(tool.at("/type").asString()).isEqualTo("function");
                assertThat(tool.at("/function/parameters/type").asString()).isEqualTo("object");
            }
            assertThat(names).containsExactlyInAnyOrder("searchRequirements", "listConfirmedRequirements",
                    "getRequirementHistory");
            assertThat(first.get("messages").size()).isEqualTo(2);
            assertThat(first.at("/messages/1/content").asString()).isEqualTo("已经确认的预约规则有哪些？");
            assertThat(calls.toString()).doesNotContain("projectId", "835709", "王经理", "【经营背景】",
                    "sourceMessageId", "sourceQuote", "toolContext", MockChatProvider.API_KEY);
            var messages = calls.getLast().get("messages");
            assertThat(messages.size()).isEqualTo(4);
            assertThat(messages.at("/2/tool_calls/0/id").asString()).isEqualTo("call-1");
            assertThat(messages.at("/3/role").asString()).isEqualTo("tool");
            assertThat(messages.at("/3/tool_call_id").asString()).isEqualTo("call-1");
            assertThat(messages.at("/3/content").asString()).contains("提前 7 天预约", "currentVersion");
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
    }

    @ParameterizedTest
    @CsvSource({"length,11,OUTPUT_TOKEN_LIMIT", "stop,32768,TOKEN_BUDGET_EXCEEDED"})
    void rejectsTruncatedOrOverBudgetTurnsBeforeTheyEnterMemory(String finish, int input, String code) throws Exception {
        String body = """
                {"sessionId":"budget-%s","message":"最多可以提前几天预约？"}
                """.formatted(finish);
        provider().respondUsing(request -> new MockChatProvider.Completion("未完成", input, 4, finish));
        try {
            var reply = mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(code)).andReturn().getResponse();
            var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(request().asyncStarted()).andReturn();
            var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(events.getContentAsString(StandardCharsets.UTF_8)).containsOnlyOnce("event:error")
                    .contains(code).doesNotContain("event:done");
            for (var failed : List.of(reply, events)) {
                mvc.perform(get("/api/v1/executions/{id}", failed.getHeader(ExecutionMonitor.HEADER)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.execution.status").value("FAILED"))
                        .andExpect(jsonPath("$.execution.errorCode").value(code))
                        .andExpect(jsonPath("$.execution.totalTokens").value(input + 4))
                        .andExpect(jsonPath("$.steps[0].calls[0].errorCode").value(code))
                        .andExpect(jsonPath("$.limits.maxTotalTokens").value(32768));
            }
        } finally {
            provider().replyWith("现在靠手写登记。");
        }
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
        assertThat(provider().lastRequest().get("messages").size()).isEqualTo(2);
    }

    @Test
    void hidesProviderErrorsInBothProtocols(CapturedOutput logs) throws Exception {
        int before = provider().requestCount();
        String body = "{\"message\":\"模拟上游故障\"}";
        var response = mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("MODEL_ERROR"))
                .andReturn().getResponse();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("private-detail", MockChatProvider.API_KEY);

        var stream = mvc.perform(post("/api/v1/chat/stream").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(request().asyncStarted())
                .andReturn();
        var events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(events).containsOnlyOnce("event:error").contains("MODEL_ERROR")
                .doesNotContain("event:done", "private-detail", MockChatProvider.API_KEY);
        for (var failed : List.of(response, stream.getResponse())) {
            var id = failed.getHeader(ExecutionMonitor.HEADER);
            assertThat(id).isNotBlank();
            var detail = mvc.perform(get("/api/v1/executions/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.execution.status").value("FAILED"))
                    .andExpect(jsonPath("$.execution.errorCode").value("MODEL_ERROR"))
                    .andExpect(jsonPath("$.execution.modelCalls").value(1))
                    .andExpect(jsonPath("$.execution.reportedCalls").value(0))
                    .andExpect(jsonPath("$.steps[0].calls[0].errorCode").value("MODEL_ERROR"))
                    .andReturn().getResponse();
            assertThat(detail.getContentAsString(StandardCharsets.UTF_8))
                    .doesNotContain("模拟上游故障", "private-detail", MockChatProvider.API_KEY);
        }
        assertThat(provider().requestCount() - before).isEqualTo(2);
        assertThat(logs.getAll()).doesNotContain("private-detail", MockChatProvider.API_KEY, "王经理", "【经营背景】");
    }
}

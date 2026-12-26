package com.devarena;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.devarena.scenario.service.ScenarioService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.ai.retry.backoff.initial-interval=10ms")
@ActiveProfiles("deepseek")
class DeepSeekChatTest extends ChatProviderTest {

    private static MockChatProvider provider;

    @Autowired
    ChatModel model;

    @Autowired
    ScenarioService scenarios;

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

    @Test
    void interleavedSessionsSendOnlyTheirOwnPromptAndHistory() throws Exception {
        String chat = "/api/v1/chat";
        mvc.perform(post(chat).contentType(MediaType.APPLICATION_JSON).content("""
                        {"sessionId":"tea","scenarioId":"tea-shop","message":"茶饮店的高峰期是什么时候？"}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scenarioId").value("tea-shop"));
        var tea = provider.lastRequest();
        String teaPrompt = tea.at("/messages/0/content").asString();
        assertThat(teaPrompt).contains("林店长", "茉莉奶绿", "10 分钟").doesNotContain("王经理", "自习室");
        assertThat(tea.get("messages").size()).isEqualTo(2);

        mvc.perform(post(chat).contentType(MediaType.APPLICATION_JSON).content("""
                        {"sessionId":"room","message":"自习室可以提前几天预约？"}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scenarioId").value("study-room"));
        var room = provider.lastRequest();
        assertThat(room.get("messages").size()).isEqualTo(2);
        assertThat(room.at("/messages/0/content").asString())
                .contains("王经理", "自习室").doesNotContain("林店长", "茉莉奶绿");

        mvc.perform(post(chat + "/stream").accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"sessionId":"tea","scenarioId":"study-room","message":"试图切换场景"}
                                """))
                .andExpect(status().isConflict()).andExpect(request().asyncNotStarted());
        assertThat(provider.lastRequest()).isSameAs(room);

        var result = mvc.perform(post(chat + "/stream").accept(MediaType.TEXT_EVENT_STREAM)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"sessionId":"tea","message":"刚才提到的高峰期有多忙？"}
                                """))
                .andExpect(request().asyncStarted()).andReturn();
        mvc.perform(asyncDispatch(result)).andExpect(status().isOk());
        var messages = provider.lastRequest().get("messages");
        assertThat(messages.size()).isEqualTo(4);
        assertThat(messages.at("/0/content").asString()).isEqualTo(teaPrompt);
        assertThat(messages.at("/1/content").asString()).isEqualTo("茶饮店的高峰期是什么时候？");
        assertThat(messages.at("/3/content").asString()).isEqualTo("刚才提到的高峰期有多忙？");
        assertThat(messages.toString()).doesNotContain("试图切换场景", "自习室可以提前几天预约");
    }

    @Test
    void failedModelCallKeepsTheChosenSceneForRetry() throws Exception {
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content("""
                        {"sessionId":"retry-tea","scenarioId":"tea-shop","message":"模拟上游故障"}
                        """))
                .andExpect(status().isBadGateway());
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content("""
                        {"sessionId":"retry-tea","scenarioId":"study-room","message":"换场景"}
                        """))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_SCENARIO_MISMATCH"));
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON).content("""
                        {"sessionId":"retry-tea","message":"重新介绍一下门店。"}
                        """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.scenarioId").value("tea-shop"));
        var messages = provider.lastRequest().get("messages");
        assertThat(messages.at("/0/content").asString()).contains("林店长").doesNotContain("王经理");
        assertThat(messages.get(messages.size() - 1).get("content").asString()).isEqualTo("重新介绍一下门店。");
    }

    @Test
    void usesNativeDeepSeekForBothEndpointsAndKeepsHistory() throws Exception {
        assertThat(model).isInstanceOf(DeepSeekChatModel.class);
        mvc.perform(post("/api/v1/chat").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionId":"visit","message":"你们怎么登记预约？"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").value("现在靠手写登记。"));

        JsonNode first = provider.lastRequest();
        assertThat(first.at("/model").asString()).isEqualTo("local-test-model");
        assertThat(first.at("/thinking/type").asString()).isEqualTo("disabled");
        assertThat(first.at("/messages/0/role").asString()).isEqualTo("system");
        String system = first.at("/messages/0/content").asString();
        var studyRoom = scenarios.findById("study-room").orElseThrow();
        assertThat(system).contains(studyRoom.client().displayName(), studyRoom.scenario().brief().name())
                .doesNotContain(studyRoom.scenario().brief().task(), "BEGINNER", "seat-conflict", "ON_TOPIC");
        for (var rule : studyRoom.rules()) {
            assertThat(system).as(rule.id()).containsOnlyOnce(rule.renderedStatement());
        }

        var stream = mvc.perform(post("/api/v1/chat/stream")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                        .content("""
                                {"sessionId":"visit","message":"一共多少座位？"}
                                """))
                .andExpect(request().asyncStarted())
                .andReturn();
        String events = mvc.perform(asyncDispatch(stream)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(events).containsSubsequence("event:delta", "共有", "120 个座位。", "event:done")
                .doesNotContain("event:error");

        JsonNode second = provider.lastRequest();
        assertThat(second.get("stream").asBoolean()).isTrue();
        assertThat(second.at("/messages/0/content").asString()).isEqualTo(system);
        assertThat(second.at("/thinking/type").asString()).isEqualTo("disabled");
        assertThat(second.at("/messages/1/content").asString()).isEqualTo("你们怎么登记预约？");
        assertThat(second.at("/messages/2/content").asString()).isEqualTo("现在靠手写登记。");
        assertThat(second.at("/messages/3/content").asString()).isEqualTo("一共多少座位？");
    }
}

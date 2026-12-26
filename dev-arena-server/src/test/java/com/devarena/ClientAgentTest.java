package com.devarena;

import java.io.IOException;

import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.service.ChatSessionService;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.test.StepVerifier;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/** 在回环地址上模拟模型提供商，覆盖 Spring AI 和 SDK 的实际 HTTP 请求。 */
@SpringBootTest(properties = "spring.ai.openai.timeout=5s")
@ActiveProfiles("openai")
class ClientAgentTest extends ChatProviderTest {

    private static MockChatProvider provider;

    @Override
    MockChatProvider provider() {
        return provider;
    }

    @Autowired
    ChatService chat;

    @Autowired
    ChatSessionService sessions;

    @DynamicPropertySource
    static void localProvider(DynamicPropertyRegistry properties) throws IOException {
        provider = new MockChatProvider("/v1");
        properties.add("OPENAI_BASE_URL", provider::baseUrl);
        properties.add("OPENAI_API_KEY", () -> MockChatProvider.API_KEY);
        properties.add("OPENAI_MODEL", () -> "local-test-model");
    }

    @AfterAll
    static void stopProvider() {
        provider.close();
    }

    @Test
    void sendsRoleAndHistoryAcrossStreamingAndBlockingCalls() {
        String question = "有多少座位？请保留 {seatCount} 这个占位符";
        var session = sessions.resolve("one", null);
        StepVerifier.create(chat.stream(session, question, trace(Operation.STREAM_CHAT)))
                .expectNext("共有", "120 个座位。")
                .verifyComplete();
        assertThat(provider.lastRequest().get("model").asString()).isEqualTo("local-test-model");
        JsonNode messages = provider.lastRequest().get("messages");
        assertThat(messages.size()).isEqualTo(2);
        assertThat(messages.get(0).get("role").asString()).isEqualTo("system");
        String system = messages.get(0).get("content").asString();
        assertThat(system).contains("王经理", "自习室经营者", "120", "减少顾客到店后的争执")
                .doesNotContain(question, "{seatCount}");
        assertThat(messages.get(1).get("content").asString()).isEqualTo(question);

        assertThat(chat.chat(session, "如何预约？", trace(Operation.CHAT))).isEqualTo("现在靠手写登记。");
        messages = provider.lastRequest().get("messages");
        assertThat(messages.size()).isEqualTo(4);
        assertThat(messages.get(0).get("content").asString()).isEqualTo(system);
        assertThat(messages.get(1).get("content").asString()).isEqualTo(question);
        assertThat(messages.get(2).get("role").asString()).isEqualTo("assistant");
        assertThat(messages.get(2).get("content").asString()).isEqualTo("共有120 个座位。");
        assertThat(messages.get(3).get("content").asString()).isEqualTo("如何预约？");

        chat.chat(sessions.resolve("two", "tea-shop"), "新会话", trace(Operation.CHAT));
        assertThat(provider.lastRequest().get("messages").size()).isEqualTo(2);
        assertThat(provider.lastRequest().at("/messages/0/content").asString())
                .contains("林店长", "茶饮店自提点单系统").doesNotContain("王经理", "自习室", "5000 元");
    }

    @Test
    void limitsHistoryToTenCompleteExchanges() {
        var session = sessions.resolve("long-session", "study-room");
        for (int i = 1; i <= 12; i++) {
            chat.chat(session, "第 " + i + " 轮", trace(Operation.CHAT));
        }
        JsonNode messages = provider.lastRequest().get("messages");
        // 系统提示词、前十轮问答、本轮问题。
        assertThat(messages.size()).isEqualTo(22);
        assertThat(messages.get(0).get("role").asString()).isEqualTo("system");
        assertThat(messages.get(1).get("content").asString()).isEqualTo("第 2 轮");
        assertThat(messages.get(21).get("content").asString()).isEqualTo("第 12 轮");
    }

    private ExecutionTrace trace(Operation operation) {
        return new ExecutionTrace(operation, "openai", TestExecutions.LIMITS);
    }
}

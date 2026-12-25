package com.devarena;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class ChatControllerTest {

    private static final String CHAT = "/api/v1/chat";

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Test
    void newSessionsAreIndependentAndCanContinueOverSse() throws Exception {
        String first = startConversation();
        String second = startConversation();
        assertThat(UUID.fromString(first)).isNotEqualTo(UUID.fromString(second));

        var stream = mvc.perform(post(CHAT + "/stream")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                        .content("""
                                {"sessionId":"%s","message":"具体说说上次遇到的情况"}
                                """.formatted(first)))
                .andExpect(request().asyncStarted())
                .andReturn();
        String events = mvc.perform(asyncDispatch(stream))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(events).containsSubsequence("event:delta", first, "说到刚才的预约", "event:done")
                .containsOnlyOnce("event:done").doesNotContain("event:error", second);
    }

    private String startConversation() throws Exception {
        var response = mvc.perform(post(CHAT).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"message":"你好，你想做什么系统？"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isString())
                .andReturn().getResponse();
        var body = json.readTree(response.getContentAsByteArray());
        assertThat(body.get("content").asString()).contains("本地演示", "线上预约系统");
        return body.get("sessionId").asString();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{", "null", "{\"message\":\"   \"}",
            "{\"message\":15}", "{\"message\":true}", "{\"sessionId\":42,\"message\":\"你好\"}",
            "{\"sessionId\":\"\",\"message\":\"你好\"}", "{\"sessionId\":\"a/b\",\"message\":\"你好\"}"})
    void rejectsInvalidRequest(String body) throws Exception {
        mvc.perform(post(CHAT).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void rejectsOversizeMessagesBeforeOpeningStream() throws Exception {
        mvc.perform(post(CHAT + "/stream")
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.TEXT_EVENT_STREAM)
                        .content("{\"message\":\"" + "字".repeat(4001) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("消息长度不能超过 4000 个字符"));
    }
}

package com.devarena;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 各模型适配器都必须保证上游错误正文不会进入客户端响应或应用日志。 */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"devarena.scenarios.path=", "devarena.scenarios.default-id=study-room"})
abstract class ChatProviderTest {

    @Autowired
    MockMvc mvc;

    @Test
    void hidesProviderErrorsInBothProtocols(CapturedOutput logs) throws Exception {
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
        assertThat(logs.getAll()).doesNotContain("private-detail", MockChatProvider.API_KEY, "王经理", "【经营背景】");
    }
}

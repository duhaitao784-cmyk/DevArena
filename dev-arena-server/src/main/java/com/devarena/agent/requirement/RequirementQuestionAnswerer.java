package com.devarena.agent.requirement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.execution.model.AgentActivity;
import com.devarena.requirement.vo.RequirementAnswer;
import com.devarena.tool.core.ToolRegistry;
import com.devarena.tool.requirement.RequirementTools;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.Resource;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 使用 Spring AI 的显式工具循环，每轮先校验整组调用，再把结果交回同一个模型。 */
@Component
@Profile("mysql")
public class RequirementQuestionAnswerer {

    private static final int MAX_CALLS = 4;
    static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final ToolCallingManager manager = ToolCallingManager.builder()
            .resolutionFallbackEnabled(false)
            .maxTotalToolCalls(MAX_CALLS)
            .toolExecutionExceptionProcessor(error -> { throw error; })
            .build();
    private final ChatModel model;
    private final String instructions;
    private final List<ToolCallback> callbacks;
    private final Set<String> allowed;

    public RequirementQuestionAnswerer(ChatModel model, ToolRegistry tools,
            @Value("classpath:prompts/requirement-question.txt") Resource prompt) throws IOException {
        this.model = model;
        this.instructions = prompt.getContentAsString(StandardCharsets.UTF_8);
        this.callbacks = tools.callbacks(RequirementAnalystAgent.ROLE);
        this.allowed = callbacks.stream().map(tool -> tool.getToolDefinition().name())
                .collect(Collectors.toUnmodifiableSet());
        if (allowed.isEmpty()) {
            throw new IllegalStateException("需求问答缺少只读工具");
        }
    }

    public RequirementAnswer answer(long projectId, String question, AgentActivity activity) {
        // 保留各适配器的具体选项类型、模型和思考模式，逐次复制后再绑定本项目。
        var builder = model.getOptions() instanceof ToolCallingChatOptions defaults
                ? defaults.mutate() : ToolCallingChatOptions.builder();
        var options = builder.toolCallbacks(callbacks.stream().map(activity::timed).toList())
                .toolContext(RequirementTools.PROJECT_ID, projectId).build();
        var prompt = new Prompt(List.of(new SystemMessage(instructions), new UserMessage(question)), options);
        var evidence = new RequirementAnswerBuilder(projectId);
        var callIds = new HashSet<String>();
        while (true) {
            var response = call(prompt, activity);
            if (response == null || response.getResults().size() != 1) {
                throw invalidAnswer();
            }
            var message = response.getResults().getFirst().getOutput();
            if (!message.hasToolCalls()) {
                return evidence.finish(message.getText());
            }
            validate(message.getToolCalls(), callIds);
            try {
                var history = manager.executeToolCalls(prompt, response).conversationHistory();
                evidence.record((ToolResponseMessage) history.getLast());
                prompt = new Prompt(history, options);
            } catch (ToolExecutionException ex) {
                if (ex.getCause() instanceof DataAccessException error) {
                    throw ApiException.databaseUnavailable(error);
                }
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "TOOL_EXECUTION_FAILED",
                        "需求查询暂时无法完成，请稍后重试");
            }
        }
    }

    private ChatResponse call(Prompt prompt, AgentActivity activity) {
        try {
            return activity.model(() -> model.call(prompt));
        } catch (RuntimeException ex) {
            throw ChatException.modelFailure(ex);
        }
    }

    private void validate(List<ToolCall> calls, Set<String> callIds) {
        if (callIds.size() + calls.size() > MAX_CALLS) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "TOOL_CALL_LIMIT",
                    "本次问答的工具调用次数已达上限，请缩小问题范围");
        }
        for (var call : calls) {
            if (!"function".equals(call.type()) || call.name() == null || !allowed.contains(call.name())) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "TOOL_NOT_ALLOWED", "模型请求了未授权的工具");
            }
            if (!StringUtils.hasText(call.id()) || !callIds.add(call.id()) || !validInput(call)) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_TOOL_ARGUMENTS",
                        "模型返回的工具调用标识或参数不合法，请重试");
            }
        }
    }

    private boolean validInput(ToolCall call) {
        String input = call.arguments();
        if (!StringUtils.hasText(input) || input.length() > 1024) {
            return false;
        }
        try {
            return RequirementTools.accepts(call.name(), JSON.readTree(input));
        } catch (JacksonException ex) {
            return false;
        }
    }

    static ApiException invalidAnswer() {
        return new ApiException(HttpStatus.BAD_GATEWAY, "INVALID_TOOL_ANSWER",
                "模型回答缺少本次工具查询的有效依据，请重试");
    }
}

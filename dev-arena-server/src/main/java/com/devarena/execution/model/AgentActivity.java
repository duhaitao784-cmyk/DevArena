package com.devarena.execution.model;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.devarena.common.exception.ChatException;
import com.devarena.execution.model.ExecutionDetail.Call;
import com.devarena.execution.model.ExecutionDetail.Kind;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionDetail.Step;
import com.devarena.execution.model.ExecutionDetail.Tokens;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

/** 单个角色在本次请求中的活动。显式传递，异步流切换线程时也不会串到其他会话。 */
public final class AgentActivity {

    private final String agentId;
    private final Operation operation;
    private final String provider;
    private final ExecutionBudget budget;
    private final long started = System.nanoTime();
    private final List<Call> calls = new ArrayList<>();
    private Pending pending;
    private boolean skipped;

    AgentActivity(String agentId, Operation operation, String provider, ExecutionBudget budget) {
        this.agentId = agentId;
        this.operation = operation;
        this.provider = provider;
        this.budget = budget;
    }

    public void checkTime() {
        budget.checkTime();
    }

    public void requireCapacity(int models, int tools) {
        budget.requireCapacity(models, tools);
    }

    /** 只对本轮设置剩余额度，保留模型、思考模式和工具权限等原选项。 */
    public ChatOptions.Builder<?> outputOptions() {
        int limit = budget.outputLimit();
        return "openai".equals(provider)
                ? OpenAiChatOptions.builder().maxCompletionTokens(limit)
                : ChatOptions.builder().maxTokens(limit);
    }

    public void skip() {
        skipped = true;
    }

    public ChatResponse model(Supplier<ChatResponse> request) {
        budget.startModel();
        begin(Kind.MODEL, provider);
        var response = budget.blocking(request);
        observe(response);
        complete();
        return response;
    }

    public String content(Supplier<ChatResponse> request) {
        return text(model(request));
    }

    public Flux<String> stream(Supplier<Flux<ChatResponse>> request) {
        return Flux.defer(() -> {
            budget.startModel();
            begin(Kind.MODEL, provider);
            return budget.streaming(request.get()).doOnNext(this::observe)
                    .mapNotNull(AgentActivity::text).filter(StringUtils::hasLength)
                    .doOnComplete(this::completeStream);
        });
    }

    private static String text(ChatResponse response) {
        var generation = response == null ? null : response.getResult();
        return generation == null ? null : generation.getOutput().getText();
    }

    /** 只包裹已授权的回调，在真正执行时计时。被参数校验拒绝的请求不记为工具调用。 */
    public ToolCallback timed(ToolCallback delegate) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return delegate.getToolDefinition();
            }

            @Override
            public ToolMetadata getToolMetadata() {
                return delegate.getToolMetadata();
            }

            @Override
            public String call(String input) {
                return invoke(() -> delegate.call(input));
            }

            @Override
            public String call(String input, ToolContext context) {
                return invoke(() -> delegate.call(input, context));
            }

            private String invoke(Supplier<String> action) {
                budget.startTool();
                begin(Kind.TOOL, getToolDefinition().name());
                String result = budget.blocking(action);
                complete();
                return result;
            }
        };
    }

    private synchronized void begin(Kind type, String name) {
        pending = new Pending(type, name);
    }

    private synchronized void observe(ChatResponse response) {
        if (pending == null || response == null) {
            return;
        }
        // 结束原因可能先于末尾的累计用量到达。空的用量分片不能清除之前的结束状态。
        var generation = response.getResult();
        if (generation != null) {
            pending.observeFinish(generation);
        }
        var usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        if (usage == null || usage instanceof EmptyUsage) {
            return;
        }
        var input = usage.getPromptTokens();
        var output = usage.getCompletionTokens();
        var total = usage.getTotalTokens();
        if (input != null && output != null && total != null && input >= 0 && output >= 0 && total >= 0) {
            // Spring AI 2.1.1 的 OpenAI 适配器为缺少 usage 的流式分片补三个零。
            // 这种占位值无法证明用量已上报，也不能覆盖此前的累计值。
            if (operation == Operation.STREAM_CHAT && "openai".equals(provider)
                    && input == 0 && output == 0 && total == 0) {
                return;
            }
            // 流中的用量是累计值，保留最后一次有效上报，不能对所有分片求和。
            pending.usage = new Tokens(input, output, total);
            budget.checkUsage(pending.usage);
        }
    }

    private synchronized void completeStream() {
        // HTTP 正常关闭或单独的 [DONE] 都不能证明正文完整。显式截断沿用预算错误码。
        if (pending != null && pending.finishReason != FinishReasonCategory.COMPLETED
                && pending.finishReason != FinishReasonCategory.TRUNCATED) {
            throw ChatException.incompleteStream();
        }
        complete();
    }

    private synchronized void complete() {
        if (pending != null && pending.type == Kind.MODEL) {
            budget.completeModel(pending.usage, pending.finishReason == FinishReasonCategory.TRUNCATED);
        } else {
            budget.checkTime();
        }
        finishCall(Status.SUCCEEDED, null);
    }

    private void finishCall(Status status, String errorCode) {
        if (pending != null) {
            calls.add(new Call(pending.type, pending.name, status, errorCode, elapsed(pending.started), pending.usage));
            pending = null;
        }
    }

    synchronized Step finish(Status status, String errorCode) {
        // 调用异常和 SSE 取消会在此处结束尚未完成的那次调用，使用外层已脱敏的错误码。
        finishCall(status, errorCode);
        var result = skipped && status == Status.SUCCEEDED ? Status.SKIPPED : status;
        return new Step(agentId, operation, result, errorCode, elapsed(started), List.copyOf(calls));
    }

    static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static final class Pending {
        private final Kind type;
        private final String name;
        private final long started = System.nanoTime();
        private Tokens usage;
        private FinishReasonCategory finishReason = FinishReasonCategory.UNSPECIFIED;

        private Pending(Kind type, String name) {
            this.type = type;
            this.name = name;
        }

        private void observeFinish(Generation generation) {
            var reason = generation.getMetadata().getFinishReasonCategory();
            if (finishReason == FinishReasonCategory.UNSPECIFIED || reason == FinishReasonCategory.TRUNCATED) {
                finishReason = reason;
                return;
            }
            // 只接受正常结束后的空尾帧。异常结束不得被后续的 stop 覆盖。
            boolean empty = reason == FinishReasonCategory.UNSPECIFIED
                    && !StringUtils.hasLength(generation.getOutput().getText());
            if (finishReason == FinishReasonCategory.COMPLETED && !empty) {
                finishReason = FinishReasonCategory.OTHER;
            }
        }
    }
}

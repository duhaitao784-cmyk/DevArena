package com.devarena.execution.model;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionDetail.Tokens;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 一次执行共用的计数和截止时间。各角色顺序运行，不能按轮次重置。 */
final class ExecutionBudget {

    private final ExecutionLimits limits;
    private final long deadline;
    private int modelCalls;
    private int toolCalls;
    private long usedTokens;

    ExecutionBudget(ExecutionLimits limits, long started) {
        this.limits = limits;
        this.deadline = started + TimeUnit.MILLISECONDS.toNanos(limits.timeoutMs());
    }

    ExecutionLimits limits() {
        return limits;
    }

    int outputLimit() {
        requireCapacity(1, 0);
        return (int) Math.min(limits.maxTotalTokens() - usedTokens, limits.maxOutputTokens());
    }

    void startModel() {
        requireCapacity(1, 0);
        modelCalls++;
    }

    void requireCapacity(int models, int tools) {
        checkTime();
        if (tools > limits.maxToolCalls() - toolCalls) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "TOOL_CALL_LIMIT",
                    "剩余工具调用额度不足，请缩小问题范围或调整执行预算");
        }
        if (models > limits.maxModelCalls() - modelCalls) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "MODEL_CALL_LIMIT",
                    "剩余模型调用额度不足，请缩小任务范围或调整执行预算");
        }
        if (usedTokens >= limits.maxTotalTokens()) {
            throw tokenLimit();
        }
    }

    void startTool() {
        requireCapacity(1, 1);
        toolCalls++;
    }

    void checkUsage(Tokens usage) {
        if (usedTokens + usage.totalTokens() > limits.maxTotalTokens()) {
            throw tokenLimit();
        }
        if (usage.outputTokens() > limits.maxOutputTokens()) {
            throw outputLimitReached();
        }
    }

    void completeModel(Tokens usage, boolean truncated) {
        checkTime();
        if (truncated) {
            throw outputLimitReached();
        }
        if (usage != null) {
            usedTokens += usage.totalTokens();
        }
    }

    private static ApiException tokenLimit() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOKEN_BUDGET_EXCEEDED",
                "本次执行的 Token 预算已用尽，请缩短输入或减少查询范围");
    }

    private static ApiException outputLimitReached() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OUTPUT_TOKEN_LIMIT",
                "模型输出超出长度限制，请缩小问题范围后重试");
    }

    private static ApiException timeout() {
        return new ApiException(HttpStatus.GATEWAY_TIMEOUT, "EXECUTION_TIMEOUT", "本次执行已超时，请稍后重试");
    }

    long checkTime() {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) {
            throw timeout();
        }
        return remaining;
    }

    /** 只在可取消的线程中运行模型或只读工具。业务写入始终由原请求线程决定。 */
    <T> T blocking(Supplier<T> request) {
        var task = new FutureTask<T>(() -> {
            checkTime();
            return request.get();
        });
        Thread.ofVirtual().name("agent-call").start(task);
        try {
            return task.get(checkTime(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException ex) {
            throw timeout();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw timeout();
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof RuntimeException failure) {
                throw failure;
            }
            if (ex.getCause() instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Agent 调用失败", ex.getCause());
        } finally {
            task.cancel(true);
        }
    }

    /** 固定截止时间，收到新分片不会延长。 */
    <T> Flux<T> streaming(Flux<T> response) {
        var alarm = Mono.delay(Duration.ofNanos(checkTime())).then(Mono.error(timeout()));
        return response.takeUntilOther(alarm);
    }
}

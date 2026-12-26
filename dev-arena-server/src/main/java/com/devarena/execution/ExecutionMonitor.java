package com.devarena.execution;

import java.util.function.Function;

import com.devarena.common.exception.ApiException;
import com.devarena.conversation.model.ChatSession;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.execution.store.ExecutionStore;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 只在入口创建跟踪对象。一次请求的所有步骤共用同一 ID，业务结束后独立保存。 */
@Component
public class ExecutionMonitor {

    public static final String HEADER = "X-Execution-Id";
    private static final Logger log = LoggerFactory.getLogger(ExecutionMonitor.class);

    private final ExecutionStore records;
    private final String provider;
    private final ExecutionLimits limits;

    public ExecutionMonitor(ExecutionStore records, @Value("${spring.ai.model.chat:none}") String provider,
                            ExecutionLimits limits) {
        this.records = records;
        this.limits = limits;
        this.provider = switch (provider) {
            case "openai", "deepseek" -> provider;
            case "none" -> "demo";
            default -> "other";
        };
    }

    public <T> T run(Operation action, HttpServletResponse response, Function<ExecutionTrace, T> task) {
        var trace = new ExecutionTrace(action, provider, limits);
        String errorCode = null;
        try {
            return task.apply(trace);
        } catch (RuntimeException ex) {
            errorCode = code(ex);
            throw ex;
        } finally {
            if (trace.bound()) {
                response.setHeader(HEADER, trace.id());
                var status = errorCode == null ? Status.SUCCEEDED : Status.FAILED;
                save(trace.finish(status, errorCode), trace.conversationId());
            }
        }
    }

    public Flux<String> stream(ChatSession session, HttpServletResponse response,
                               Function<ExecutionTrace, Flux<String>> task) {
        var trace = new ExecutionTrace(Operation.STREAM_CHAT, provider, limits);
        trace.bind(session);
        response.setHeader(HEADER, trace.id());
        // 在业务流转换成 SSE error/done 事件之前捕获终态。取消订阅时同样只收尾一次。
        return Flux.usingWhen(Mono.just(trace), task,
                run -> saveAsync(run, Status.SUCCEEDED, null),
                (run, ex) -> saveAsync(run, Status.FAILED, code(ex)),
                run -> saveAsync(run, Status.CANCELLED, null));
    }

    private Mono<Void> saveAsync(ExecutionTrace trace, Status status, String code) {
        // 先冻结结果，避免将等待 JDBC 工作线程的时间计入模型耗时。
        var detail = trace.finish(status, code);
        return Mono.<Void>fromRunnable(() -> save(detail, trace.conversationId()))
                .subscribeOn(Schedulers.boundedElastic());
    }

    private void save(ExecutionDetail detail, Long conversationId) {
        try {
            records.save(detail, conversationId);
        } catch (RuntimeException ex) {
            // 观测数据故障不能改变已提交的业务结果，也不能泄漏 SQL、上游错误正文或凭据。
            log.warn("Could not record execution {} ({})",
                    detail.execution().executionId(), ex.getClass().getSimpleName());
        }
    }

    private static String code(Throwable failure) {
        if (failure instanceof ApiException api) {
            return api.error().code();
        }
        if (failure instanceof DataAccessException || failure instanceof TransactionException) {
            return "DATABASE_UNAVAILABLE";
        }
        return "INTERNAL_ERROR";
    }
}

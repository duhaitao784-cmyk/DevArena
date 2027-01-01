package com.devarena.clienttask;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.acceptance.ProjectRunGuard;
import com.devarena.agent.client.ClientAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.execution.ExecutionMonitor;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.orchestration.AgentRegistry;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class ClientDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(ClientDeliveryService.class);

    private final ProjectRunGuard guard;
    private final ClientTaskService tasks;
    private final StudyRoomService rooms;
    private final ExecutionMonitor monitor;
    private final ClientAgent client;
    private final String provider;
    private final ConcurrentHashMap<Key, CompletableFuture<ClientTask>> pending = new ConcurrentHashMap<>();

    public ClientDeliveryService(ProjectRunGuard guard, ClientTaskService tasks, StudyRoomService rooms,
                                 ExecutionMonitor monitor, AgentRegistry agents,
                                 @Value("${spring.ai.model.chat:none}") String provider) {
        this.guard = guard;
        this.tasks = tasks;
        this.rooms = rooms;
        this.monitor = monitor;
        this.client = agents.require(ClientAgent.ROLE);
        this.provider = provider;
    }

    private record Key(long project, long task, String run) {
    }

    /** 同一份报告的并发请求共用回执。项目互斥覆盖试订、清理和收尾，数据库锁仅用于首尾两个事务。 */
    public ClientTask deliver(long projectId, long taskId, String runId, boolean live, HttpServletResponse response) {
        var key = new Key(projectId, taskId, runId);
        var promise = new CompletableFuture<ClientTask>();
        var prior = pending.putIfAbsent(key, promise);
        if (prior != null) {
            try {
                return prior.join();
            } catch (CompletionException ex) {
                if (ex.getCause() instanceof RuntimeException failure) {
                    throw failure;
                }
                throw ex;
            }
        }
        try {
            var result = guard.execute(projectId, ProjectRunGuard.Operation.DELIVERY, () -> {
                if (live && !Set.of("openai", "deepseek").contains(provider)) {
                    throw new ApiException(HttpStatus.CONFLICT, "LIVE_DELIVERY_DISABLED",
                            "当前环境不支持真实模型，请取消勾选后使用本地反馈。尚未开始试订。");
                }
                var submission = tasks.begin(projectId, taskId, runId);
                if (submission.replay() != null) {
                    return submission.replay();
                }
                return inspect(submission, live, response);
            });
            promise.complete(result);
            return result;
        } catch (RuntimeException | Error ex) {
            promise.completeExceptionally(ex);
            throw ex;
        } finally {
            pending.remove(key, promise);
        }
    }

    private ClientTask inspect(ClientTaskService.Submission submission, boolean live, HttpServletResponse response) {
        var item = submission.started();
        DeliveryReceipt completed;
        try {
            var evidence = new DeliveryInspection(rooms, item).execute(submission.existingOrder());
            var facts = DeliveryFeedback.local(item.fromDays(), item.toDays(), evidence)
                    .after(submission.previous(), evidence);
            completed = item.finish(evidence, live ? speak(item, facts, response) : facts);
        } catch (RuntimeException ex) {
            log.warn("Delivery interrupted for {} ({})", item.runId(), ex.getClass().getSimpleName());
            completed = item.blocked(DeliveryFeedback.interrupted());
        }
        try {
            return tasks.finish(completed);
        } catch (RuntimeException ex) {
            // 可能已提交。在客户端展示带清理信息的副本，禁止自动重发。
            log.warn("Delivery storage unconfirmed for {} ({})", item.runId(), ex.getClass().getSimpleName());
            throw new SaveFailure(completed);
        }
    }

    private DeliveryFeedback speak(DeliveryReceipt item, DeliveryFeedback facts, HttpServletResponse response) {
        try {
            return monitor.run(Operation.REVIEW_DELIVERY, response, trace -> {
                trace.bind(item.projectId(), null, null);
                var activity = trace.begin(ClientAgent.ROLE, Operation.REVIEW_DELIVERY);
                String text = client.reviewDelivery(facts, activity);
                return facts.withComment(text, provider, trace.id());
            });
        } catch (RuntimeException ex) {
            // 执行监控保留失败码，交付结论不依赖模型可用性。
            return facts.withComment(null, provider, response.getHeader(ExecutionMonitor.HEADER));
        }
    }

    static final class SaveFailure extends ApiException {
        final DeliveryReceipt receipt;

        SaveFailure(DeliveryReceipt receipt) {
            super(HttpStatus.SERVICE_UNAVAILABLE, "DELIVERY_SAVE_FAILED", "无法确认交付已保存，请保留清理信息并刷新来信核对");
            this.receipt = receipt;
        }
    }
}

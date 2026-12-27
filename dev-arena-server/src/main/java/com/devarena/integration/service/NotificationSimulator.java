package com.devarena.integration.service;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.IntegrationProperties;
import com.devarena.integration.model.StudyRoom;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

/** 本机模拟通知服务。仅在收到学员应用发来的有效通知后，才启动本轮的送达计时。 */
@Component
@Profile("mysql")
public final class NotificationSimulator implements AutoCloseable {

    public static final String TOKEN_HEADER = "X-DevArena-Notification-Token";
    public static final int MIN_DELAY_MS = 100;
    public static final int MAX_DELAY_MS = 5000;

    public record Receipt(String receiptId, String reservationId, String status) {
    }

    public record Delivery(Receipt receipt, long receivedNanos, long deliveredNanos) {
    }

    private final ConcurrentHashMap<String, Session> active = new ConcurrentHashMap<>();
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1,
            Thread.ofPlatform().name("notification-simulator").daemon(true).factory());
    private final int timeoutMs;

    public NotificationSimulator(IntegrationProperties properties) {
        timeoutMs = properties.timeoutMs();
        timer.setRemoveOnCancelPolicy(true);
    }

    public Session open(long projectId, Create request, int delayMs) {
        if (delayMs < MIN_DELAY_MS || delayMs > MAX_DELAY_MS) {
            throw ApiException.invalid("模拟通知延迟应为 100 至 5000 毫秒");
        }
        var session = new Session(projectId, request, delayMs);
        active.put(session.token, session);
        return session;
    }

    public CompletionStage<Receipt> accept(String token, byte[] payload) {
        var session = active.get(token);
        if (session == null) {
            throw unavailable();
        }
        try {
            return session.receive(LearnerHttpClient.JSON.readValue(payload, Reservation.class));
        } catch (JacksonException ex) {
            throw ApiException.invalid("请提供完整的已确认预约");
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOTIFICATION_SESSION_NOT_FOUND", "未找到对应的通知演练");
    }

    @Override
    public void close() {
        active.values().forEach(Session::close);
        timer.shutdownNow();
    }

    /** 每轮只接收一笔预约，完全相同的重复通知共用同一张回执和同一个定时任务。 */
    public final class Session implements AutoCloseable {
        private final String token = UUID.randomUUID().toString();
        private final long origin = System.nanoTime();
        private final long projectId;
        private final Create request;
        private final int delayMs;
        private final CompletableFuture<Long> received = new CompletableFuture<>();
        private final CompletableFuture<Delivery> delivered = new CompletableFuture<>();
        private ScheduledFuture<?> task;
        private String reservationId;
        private boolean closed;

        private Session(long projectId, Create request, int delayMs) {
            this.projectId = projectId;
            this.request = request;
            this.delayMs = delayMs;
        }

        String tokenFor(long project, Create booking) {
            if (project != projectId || !request.equals(booking) || active.get(token) != this) {
                throw unavailable();
            }
            return token;
        }

        public long elapsedNanos() {
            return System.nanoTime() - origin;
        }

        private synchronized CompletionStage<Receipt> receive(Reservation row) {
            if (closed || row == null || row.projectId() != projectId || !request.requestId().equals(row.requestId())
                    || !request.customerId().equals(row.customerId()) || !request.seatId().equals(row.seatId())
                    || !request.date().equals(row.date()) || !request.startTime().equals(row.startTime())
                    || !request.endTime().equals(row.endTime()) || row.status() != StudyRoom.Status.CONFIRMED
                    || !StudyRoom.validId(row.reservationId())) {
                throw unavailable();
            }
            if (reservationId == null) {
                reservationId = row.reservationId();
                long arrival = elapsedNanos();
                task = timer.schedule(() -> deliver(arrival), delayMs, TimeUnit.MILLISECONDS);
                received.complete(arrival);
            } else if (!reservationId.equals(row.reservationId())) {
                throw new ApiException(HttpStatus.CONFLICT, "NOTIFICATION_CONFLICT", "本轮已接收其他预约的通知");
            }
            return delivered.thenApply(Delivery::receipt);
        }

        private synchronized void deliver(long arrival) {
            if (!closed) {
                var receipt = new Receipt(UUID.randomUUID().toString(), reservationId, "DELIVERED");
                delivered.complete(new Delivery(receipt, arrival, elapsedNanos()));
            }
        }

        public Long awaitArrival() {
            Long arrival = await(received, timeoutMs);
            return arrival == null ? finishReceiving() : arrival;
        }

        /** 等待到期或创建失败后，原子地截止首次接收，已接收的通知仍可完成送达。 */
        public synchronized Long finishReceiving() {
            if (!received.isDone()) {
                closed = true;
                active.remove(token, this);
            }
            return received.isCompletedExceptionally() ? null : received.getNow(null);
        }

        public boolean isDelivered() {
            return delivered.isDone();
        }

        public Delivery awaitDelivery() {
            return await(delivered, delayMs + timeoutMs);
        }

        private <T> T await(CompletableFuture<T> result, int limitMs) {
            try {
                return result.get(limitMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException ex) {
                return null;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "NOTIFICATION_INTERRUPTED", "等待通知时被中断");
            } catch (ExecutionException ex) {
                throw unavailable();
            }
        }

        @Override
        public synchronized void close() {
            closed = true;
            active.remove(token, this);
            if (task != null) {
                task.cancel(false);
            }
            if (!received.isDone()) {
                received.completeExceptionally(unavailable());
            }
            if (!delivered.isDone()) {
                delivered.completeExceptionally(unavailable());
            }
        }
    }
}

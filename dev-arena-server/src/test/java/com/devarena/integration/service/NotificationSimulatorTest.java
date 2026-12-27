package com.devarena.integration.service;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.IntegrationProperties;
import com.devarena.integration.model.StudyRoom.Create;
import com.devarena.integration.model.StudyRoom.Reservation;
import com.devarena.integration.model.StudyRoom.Status;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationSimulatorTest {

    private static final Create REQUEST = new Create("notice-1", "guest-1", "A01", "2030-06-02", "09:00", "11:00");
    private final NotificationSimulator simulator = new NotificationSimulator(new IntegrationProperties(Set.of(8081), 200));

    @AfterEach
    void stop() {
        simulator.close();
    }

    @Test
    void coalescesRetriesIntoOneDelayedDeliveryAndExpiresTheToken() throws Exception {
        String token;
        try (var session = simulator.open(1, REQUEST, 150)) {
            token = session.tokenFor(1, REQUEST);
            var first = simulator.accept(token, payload(1, "r1")).toCompletableFuture();
            var retry = simulator.accept(token, payload(1, "r1")).toCompletableFuture();
            assertThatThrownBy(() -> simulator.accept(token, payload(1, "different")))
                    .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.status()).isEqualTo(HttpStatus.CONFLICT));
            var delivery = session.awaitDelivery();
            assertThat(delivery.receivedNanos()).isEqualTo(session.awaitArrival());
            assertThat(delivery.deliveredNanos() - delivery.receivedNanos())
                    .isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(150));
            assertThat(first.get(1, TimeUnit.SECONDS)).isEqualTo(delivery.receipt()).isEqualTo(retry.join());
            assertThat(delivery.receipt().status()).isEqualTo("DELIVERED");
            assertThat(delivery.receipt().reservationId()).isEqualTo("r1");
        }
        assertThatThrownBy(() -> simulator.accept(token, payload(1, "r1"))).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsCrossProjectAndMalformedNoticesBeforeStartingTheTimer() {
        try (var a = simulator.open(1, REQUEST, 100); var b = simulator.open(2, REQUEST, 100)) {
            String token = a.tokenFor(1, REQUEST);
            assertThatThrownBy(() -> a.tokenFor(2, REQUEST)).isInstanceOf(ApiException.class);
            assertThatThrownBy(() -> simulator.accept(token, payload(2, "r1"))).isInstanceOf(ApiException.class);
            String original = new String(payload(1, "r1"), StandardCharsets.UTF_8);
            for (String invalid : new String[]{"{}", original + "{}", original.replace("{", "{\"extra\":1,"),
                    original.replace("{", "{\"projectId\":1,"), original.replace("CONFIRMED", "CANCELLED"),
                    original.replace("guest-1", "guest-2"), original.replace("notice-1", "notice-2"),
                    original.replace("A01", "B01"), original.replace("09:00", "10:00"),
                    original.replace("2030-06-02", "2030-06-03"), original.replace("r1", "bad/id")}) {
                assertThatThrownBy(() -> simulator.accept(token, invalid.getBytes(StandardCharsets.UTF_8)))
                        .isInstanceOf(ApiException.class);
            }
            simulator.accept(b.tokenFor(2, REQUEST), payload(2, "r1"));
            assertThat(a.awaitArrival()).isNull();
            assertThat(a.isDelivered()).isFalse();
            assertThat(b.awaitDelivery().receipt().reservationId()).isEqualTo("r1");
            assertThatThrownBy(() -> simulator.accept(token, payload(1, "r1"))).isInstanceOf(ApiException.class);
        }
    }

    @Test
    void cancelsPendingDeliveryAndBoundsTheDelay() {
        assertThatThrownBy(() -> simulator.open(1, REQUEST, 99)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> simulator.open(1, REQUEST, 5001)).isInstanceOf(ApiException.class);
        var session = simulator.open(1, REQUEST, 5000);
        String token = session.tokenFor(1, REQUEST);
        var receipt = simulator.accept(token, payload(1, "r1")).toCompletableFuture();
        assertThat(receipt).isNotDone();
        session.close();
        assertThat(receipt).isCompletedExceptionally();
        assertThatThrownBy(() -> simulator.accept(token, payload(1, "r1"))).isInstanceOf(ApiException.class);
    }

    private static byte[] payload(long project, String reservation) {
        return LearnerHttpClient.JSON.writeValueAsBytes(new Reservation(project, reservation, REQUEST.requestId(),
                REQUEST.customerId(), REQUEST.seatId(), REQUEST.date(), REQUEST.startTime(), REQUEST.endTime(),
                Status.CONFIRMED));
    }
}

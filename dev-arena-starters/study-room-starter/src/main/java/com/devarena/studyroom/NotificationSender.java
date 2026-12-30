package com.devarena.studyroom;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
class NotificationSender {

    static final String HEADER = "X-DevArena-Notification-Token";
    private static final Logger LOG = LoggerFactory.getLogger(NotificationSender.class);
    private final JsonMapper json;
    private final URI endpoint;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2)).version(HttpClient.Version.HTTP_1_1)
            .proxy(HttpClient.Builder.NO_PROXY).followRedirects(HttpClient.Redirect.NEVER).build();

    NotificationSender(JsonMapper json, @Value("${learner.notification-port}") int port,
                       @Value("${server.port}") int localPort) {
        this.json = json;
        if (port != 0 && (port < 1024 || port > 65535 || port == localPort)) {
            throw new IllegalArgumentException("通知端口应指向本机 DevArena 后端，设为 0 可关闭通知");
        }
        endpoint = port == 0 ? null : URI.create("http://127.0.0.1:" + port + "/dev-arena/v1/mock/notifications");
    }

    boolean enabled() {
        return endpoint != null;
    }

    void validate(String token) {
        if (token != null && (!enabled() || !token.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"))) {
            throw BookingException.invalidRequest();
        }
    }

    // 预约已写入并已释放锁。模拟通知延迟或失败都不影响预约结果。
    void send(String token, ReservationReceipt receipt) {
        try {
            var request = HttpRequest.newBuilder(endpoint)
                    .header(HEADER, token).header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(receipt))).build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, failure) -> {
                if (failure != null || response.statusCode() != 200) {
                    warn();
                }
            });
        } catch (RuntimeException ex) {
            warn();
        }
    }

    private void warn() {
        LOG.warn("模拟通知未获得送达回执，预约仍然有效。请核对后端端口和演练报告。");
    }
}

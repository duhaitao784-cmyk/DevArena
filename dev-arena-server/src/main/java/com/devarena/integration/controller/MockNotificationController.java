package com.devarena.integration.controller;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.CompletionStage;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.service.NotificationSimulator;
import com.devarena.integration.service.NotificationSimulator.Receipt;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 学员应用专用的本机接收端，不提供设置延迟、发送外部消息或查询其他演练的接口。 */
@RestController
@Profile("mysql")
public class MockNotificationController {

    private static final int MAX_BYTES = 4096;
    private final NotificationSimulator simulator;

    public MockNotificationController(NotificationSimulator simulator) {
        this.simulator = simulator;
    }

    @PostMapping(path = "/dev-arena/v1/mock/notifications", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CompletionStage<ResponseEntity<Receipt>> receive(HttpServletRequest request) throws IOException {
        if (!"127.0.0.1".equals(request.getRemoteAddr())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "LOCAL_NOTIFICATION_ONLY", "模拟通知仅接受本机调用");
        }
        var tokens = Collections.list(request.getHeaders(NotificationSimulator.TOKEN_HEADER));
        if (request.getQueryString() != null || tokens.size() != 1 || tokens.getFirst().length() != 36) {
            throw ApiException.invalid("请使用本轮通知标识，且不要携带查询参数");
        }
        byte[] payload = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (payload.length > MAX_BYTES) {
            throw ApiException.invalid("模拟通知过大");
        }
        return simulator.accept(tokens.getFirst(), payload)
                .thenApply(receipt -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(receipt));
    }
}

package com.devarena.clienttask;

import java.util.List;
import java.util.UUID;

import com.devarena.common.exception.ApiException;
import com.devarena.conversation.vo.ConversationResponse;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@RestController
@Profile("mysql")
@RequestMapping(value = "/api/v1/projects/{projectId}/client-tasks", produces = {"application/json", "application/*+json"})
public class ClientTaskController {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final ClientTaskService tasks;
    private final ClientDeliveryService deliveries;

    public ClientTaskController(ClientTaskService tasks, ClientDeliveryService deliveries) {
        this.tasks = tasks;
        this.deliveries = deliveries;
    }

    @GetMapping
    public ResponseEntity<List<ClientTask>> list(@PathVariable @Positive long projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tasks.list(projectId));
    }

    @PostMapping("/{taskId}/conversation")
    public ConversationResponse contact(@PathVariable @Positive long projectId, @PathVariable @Positive long taskId) {
        return tasks.contact(projectId, taskId);
    }

    @GetMapping("/{taskId}/deliveries")
    public ResponseEntity<List<DeliveryReceipt>> history(@PathVariable @Positive long projectId,
                                                        @PathVariable @Positive long taskId,
                                                        @RequestParam(defaultValue = "2147483647") @Positive int before,
                                                        @RequestParam(defaultValue = "10") @Positive @Max(30) int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tasks.history(projectId, taskId, before, limit));
    }

    @GetMapping("/{taskId}/deliveries/{attempt}")
    public ResponseEntity<DeliveryReceipt> receipt(@PathVariable @Positive long projectId,
                                                   @PathVariable @Positive long taskId, @PathVariable @Positive int attempt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tasks.receipt(projectId, taskId, attempt));
    }

    @PostMapping(path = "/{taskId}/deliver", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ClientTask deliver(@PathVariable @Positive long projectId, @PathVariable @Positive long taskId,
                              @RequestBody byte[] body, @RequestParam MultiValueMap<String, String> params,
                              HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!params.isEmpty()) {
            throw ApiException.invalid("交付不接受查询参数");
        }
        var input = parse(body);
        return deliveries.deliver(projectId, taskId, input.runId(), input.live(), response);
    }

    private record Delivery(String runId, boolean live) {
    }

    // 模型可能计费。默认只使用本地反馈，拒绝重复键、隐式转换、额外字段和附加文档。
    private static Delivery parse(byte[] body) {
        try {
            var root = JSON.readTree(body);
            if (root.isObject() && root.path("runId").isString()) {
                String id = root.get("runId").asString();
                if (UUID.fromString(id).toString().equals(id)) {
                    if (root.size() == 1) {
                        return new Delivery(id, false);
                    }
                    if (root.size() == 2 && root.path("mode").isString()) {
                        String mode = root.get("mode").asString();
                        if ("DEMO".equals(mode) || "LIVE".equals(mode)) {
                            return new Delivery(id, "LIVE".equals(mode));
                        }
                    }
                }
            }
        } catch (JacksonException | IllegalArgumentException ex) {
            // 不回显请求正文。
        }
        throw ApiException.invalid("请提交验收编号 runId，反馈模式 mode 可省略或使用 DEMO、LIVE");
    }

    public record Unconfirmed(String code, String message, DeliveryReceipt receipt) {
    }

    @ExceptionHandler(ClientDeliveryService.SaveFailure.class)
    ResponseEntity<Unconfirmed> saveFailed(ClientDeliveryService.SaveFailure ex) {
        return ResponseEntity.status(ex.status()).body(new Unconfirmed(ex.error().code(), ex.getMessage(), ex.receipt));
    }
}

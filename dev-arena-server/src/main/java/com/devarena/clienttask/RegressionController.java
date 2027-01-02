package com.devarena.clienttask;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.devarena.common.exception.ApiException;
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
@RequestMapping(value = "/api/v1/projects/{projectId}/regressions", produces = {"application/json", "application/*+json"})
public class RegressionController {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final RegressionService service;
    private final RegressionBatchService batches;

    public RegressionController(RegressionService service, RegressionBatchService batches) {
        this.service = service;
        this.batches = batches;
    }

    @GetMapping
    public ResponseEntity<RegressionNotebook> notebook(@PathVariable @Positive long projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.notebook(projectId));
    }

    @GetMapping("/batches")
    public ResponseEntity<List<RegressionBatch>> batches(@PathVariable @Positive long projectId,
                                                         @RequestParam(defaultValue = "2147483647") @Positive int before,
                                                         @RequestParam(defaultValue = "10") @Positive @Max(30) int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(batches.history(projectId, before, limit));
    }

    @GetMapping("/batches/{batchId}")
    public ResponseEntity<RegressionBatch> batch(@PathVariable @Positive long projectId, @PathVariable String batchId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(batches.find(projectId, uuid(batchId)));
    }

    @PostMapping(path = "/batches", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RegressionBatch batch(@PathVariable @Positive long projectId, @RequestBody byte[] body,
                                 @RequestParam MultiValueMap<String, String> params, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!params.isEmpty()) {
            throw ApiException.invalid("批量复测不接受查询参数");
        }
        return batches.run(projectId, parseBatch(body));
    }

    private static RegressionBatch.Request parseBatch(byte[] body) {
        try {
            var root = JSON.readTree(body);
            var version = root.path("integrationVersion");
            var rule = root.path("ruleChangeId");
            var rows = root.path("items");
            if (root.isObject() && root.size() == 4 && root.path("batchId").isString()
                    && version.isIntegralNumber() && version.canConvertToInt() && version.asInt() > 0
                    && rule.isIntegralNumber() && rule.canConvertToLong() && rule.asLong() >= 0
                    && rows.isArray() && rows.size() <= RegressionBatch.MAX_ITEMS) {
                var items = new ArrayList<RegressionBatch.Selection>();
                for (var row : rows) {
                    var task = row.path("taskId");
                    var failed = row.path("failedAttempt");
                    var attempts = row.path("attempts");
                    if (row.size() != 4 || !row.path("check").isString() || row.path("check").asString().isBlank()
                            || !task.isIntegralNumber() || !task.canConvertToLong() || task.asLong() < 1
                            || !failed.isIntegralNumber() || !failed.canConvertToInt() || failed.asInt() < 1
                            || !attempts.isIntegralNumber() || !attempts.canConvertToInt() || attempts.asInt() < 0) {
                        throw ApiException.invalid("请按清单提交来信、检查项、原失败次数和已练习次数");
                    }
                    items.add(new RegressionBatch.Selection(task.asLong(), row.get("check").asString(),
                            failed.asInt(), attempts.asInt()));
                }
                return new RegressionBatch.Request(uuid(root.get("batchId").asString()), version.asInt(),
                        rule.asLong(), items);
            }
        } catch (JacksonException ex) {
            // 不回显请求正文。
        }
        throw ApiException.invalid("请提交批次编号 batchId、接入版本 integrationVersion、规则来源 ruleChangeId 和练习项 items");
    }

    @GetMapping("/{taskId}/{check}/runs")
    public ResponseEntity<List<RegressionRun>> history(@PathVariable @Positive long projectId,
                                                       @PathVariable @Positive long taskId, @PathVariable String check,
                                                       @RequestParam(defaultValue = "2147483647") @Positive int before,
                                                       @RequestParam(defaultValue = "10") @Positive @Max(30) int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.history(projectId, taskId, check, before, limit));
    }

    @GetMapping("/{taskId}/{check}/runs/{runId}")
    public ResponseEntity<RegressionRun> receipt(@PathVariable @Positive long projectId,
                                                 @PathVariable @Positive long taskId, @PathVariable String check,
                                                 @PathVariable String runId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.find(projectId, taskId, check, uuid(runId)));
    }

    @PostMapping(path = "/{taskId}/{check}/run", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RegressionRun run(@PathVariable @Positive long projectId, @PathVariable @Positive long taskId,
                             @PathVariable String check, @RequestBody byte[] body,
                             @RequestParam MultiValueMap<String, String> params, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (!params.isEmpty()) {
            throw ApiException.invalid("专项复测不接受查询参数");
        }
        return service.run(projectId, taskId, check, parse(body));
    }

    private static String uuid(String value) {
        try {
            if (UUID.fromString(value).toString().equals(value)) {
                return value;
            }
        } catch (IllegalArgumentException ex) {
            // 仅接受规范的小写 UUID。
        }
        throw ApiException.invalid("练习编号必须是小写 UUID");
    }

    private static RegressionService.Request parse(byte[] body) {
        try {
            var root = JSON.readTree(body);
            var version = root.path("integrationVersion");
            var rule = root.path("ruleChangeId");
            var attempt = root.path("failedAttempt");
            if (root.isObject() && root.size() == 4 && root.path("runId").isString()
                    && version.isIntegralNumber() && version.canConvertToInt() && version.asInt() > 0
                    && rule.isIntegralNumber() && rule.canConvertToLong() && rule.asLong() >= 0
                    && attempt.isIntegralNumber() && attempt.canConvertToInt() && attempt.asInt() > 0) {
                return new RegressionService.Request(uuid(root.get("runId").asString()), version.asInt(),
                        rule.asLong(), attempt.asInt());
            }
        } catch (JacksonException ex) {
            // 不回显请求正文。
        }
        throw ApiException.invalid("请提交练习编号 runId、接入版本 integrationVersion、规则来源 ruleChangeId 和返工次数 failedAttempt");
    }

    public record Unconfirmed<T>(String code, String message, T receipt) {
    }

    @ExceptionHandler(RegressionService.SaveFailure.class)
    ResponseEntity<Unconfirmed<RegressionRun>> saveFailed(RegressionService.SaveFailure ex) {
        return ResponseEntity.status(ex.status()).body(new Unconfirmed<>(ex.error().code(), ex.getMessage(), ex.receipt));
    }

    @ExceptionHandler(RegressionBatchService.SaveFailure.class)
    ResponseEntity<Unconfirmed<RegressionBatch>> saveFailed(RegressionBatchService.SaveFailure ex) {
        return ResponseEntity.status(ex.status()).body(new Unconfirmed<>(ex.error().code(), ex.getMessage(), ex.receipt));
    }
}

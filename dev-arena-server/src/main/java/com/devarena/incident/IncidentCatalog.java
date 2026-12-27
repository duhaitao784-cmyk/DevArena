package com.devarena.incident;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.devarena.acceptance.StudyRoomSuite;
import com.devarena.common.exception.ApiException;
import com.devarena.integration.service.NotificationSimulator;
import com.devarena.scenario.model.Scenario;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;

/** 演练定义与采访上下文分开保存。计划只描述预定义动作，不能携带脚本或调用地址。 */
public record IncidentCatalog(
        @Positive int schemaVersion,
        @NotBlank @Pattern(regexp = Scenario.ID_PATTERN) String scenarioId,
        @Positive int scenarioRevision,
        @Positive int revision,
        @NotBlank String suiteVersion,
        @NotEmpty List<@NotNull @Valid Incident> incidents) {

    public IncidentCatalog {
        incidents = incidents == null ? List.of() : List.copyOf(incidents);
    }

    Incident require(String incidentId) {
        return incidents.stream().filter(item -> item.id().equals(incidentId))
                .findFirst().orElseThrow(IncidentCatalog::notFound);
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "INCIDENT_NOT_FOUND", "当前场景没有该故障演练");
    }

    public record Incident(
            @NotBlank @Size(max = 64) @Pattern(regexp = Scenario.ID_PATTERN) String id,
            @NotNull @Valid Brief brief,
            @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
            @NotEmpty List<@NotBlank String> baselineCaseIds,
            @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
            @NotNull @Valid Plan plan) {
        public Incident {
            baselineCaseIds = baselineCaseIds == null ? List.of() : List.copyOf(baselineCaseIds);
        }
    }

    public record Brief(@NotBlank @Size(max = 80) String title, @NotNull Scenario.Difficulty difficulty,
                        @NotBlank @Size(max = 500) String symptom, @NotBlank @Size(max = 500) String task) {
    }

    public enum Action { RETRY_CREATE, RACE_SEAT, DELAY_NOTIFICATION }

    public enum Evidence {
        REQUEST_RECEIPTS, RESERVATION_STATE, CONCURRENT_WINDOW, SEAT_AVAILABILITY, NOTIFICATION_RECEIPTS, CLEANUP
    }

    public record Plan(@NotNull Action action,
                       @Min(2) @Max(3) Integer attempts,
                       @Min(2) @Max(4) Integer participants,
                       @Min(NotificationSimulator.MIN_DELAY_MS) @Max(NotificationSimulator.MAX_DELAY_MS) Integer delayMs,
                       @NotEmpty List<@NotNull Evidence> evidence,
                       @NotBlank @Size(max = 500) String expected) {
        public Plan {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
        }
    }

    private static final Set<String> BOOKING_CASES = Set.of(
            "SELECT_SEAT", "CREATE", "QUERY_CONFIRMED", "CANCEL", "QUERY_CANCELLED", "RELEASE");

    /** 字段格式由 YAML 读取器校验，此处检查跨文件引用和动作所需的条件。 */
    public void validateFor(Scenario scenario) {
        var suite = StudyRoomSuite.current();
        require(schemaVersion == 1, "仅支持演练目录 schemaVersion 1");
        require(scenarioId.equals(scenario.id()), "scenarioId 必须与所在场景一致");
        require(scenarioRevision == scenario.revision(), "scenarioRevision 必须匹配场景 revision");
        require(scenarioId.equals(suite.scenarioId()), "当前演练动作只适用于自习室");
        require(suiteVersion.equals(suite.suiteVersion()), "suiteVersion 必须与当前验收套件一致");
        var available = suite.cases().stream().map(StudyRoomSuite.Case::id).collect(Collectors.toSet());
        var ids = new HashSet<String>();
        for (int i = 0; i < incidents.size(); i++) {
            var incident = incidents.get(i);
            String path = "incidents[" + i + "].";
            require(ids.add(incident.id()), path + "id 重复");
            var cases = new HashSet<>(incident.baselineCaseIds());
            require(cases.size() == incident.baselineCaseIds().size(), path + "baselineCaseIds 编号重复");
            require(available.containsAll(cases), path + "baselineCaseIds 含未知用例");
            require(cases.containsAll(BOOKING_CASES), path + "baselineCaseIds 缺少选座、预约、查询或清理用例");
            validatePlan(path, incident.plan(), cases);
        }
    }

    private static void validatePlan(String path, Plan plan, Set<String> cases) {
        var evidence = new HashSet<>(plan.evidence());
        require(evidence.size() == plan.evidence().size(), path + "plan.evidence 重复");
        require(evidence.containsAll(Set.of(Evidence.REQUEST_RECEIPTS, Evidence.RESERVATION_STATE, Evidence.CLEANUP)),
                path + "plan.evidence 必须包含请求回执、预约状态和清理证据");
        require(plan.action() == Action.RACE_SEAT || !evidence.contains(Evidence.CONCURRENT_WINDOW),
                path + "plan.evidence 只有抢座动作能提供并发时间证据");
        require(plan.action() == Action.DELAY_NOTIFICATION || !evidence.contains(Evidence.NOTIFICATION_RECEIPTS),
                path + "plan.evidence 只有通知延迟动作能提供通知回执");
        switch (plan.action()) {
            case RETRY_CREATE -> {
                require(plan.attempts() != null && plan.participants() == null && plan.delayMs() == null,
                        path + "plan 重试动作只允许且必须设置 attempts");
                require(cases.contains("REPLAY_CREATE"), path + "baselineCaseIds 缺少 REPLAY_CREATE");
            }
            case RACE_SEAT -> {
                require(plan.participants() != null && plan.attempts() == null && plan.delayMs() == null,
                        path + "plan 抢座动作只允许且必须设置 participants");
                require(cases.containsAll(Set.of("HIDE_OCCUPIED", "REJECT_OVERLAP")),
                        path + "baselineCaseIds 缺少 HIDE_OCCUPIED 或 REJECT_OVERLAP");
                require(evidence.containsAll(Set.of(Evidence.CONCURRENT_WINDOW, Evidence.SEAT_AVAILABILITY)),
                        path + "plan.evidence 缺少并发时间或空位证据");
            }
            case DELAY_NOTIFICATION -> {
                require(plan.delayMs() != null && plan.attempts() == null && plan.participants() == null,
                        path + "plan 通知延迟动作只允许且必须设置 delayMs");
                require(evidence.contains(Evidence.NOTIFICATION_RECEIPTS), path + "plan.evidence 缺少通知回执");
            }
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }
}

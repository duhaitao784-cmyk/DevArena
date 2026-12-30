package com.devarena.integration.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

import com.devarena.common.exception.ApiException;
import com.devarena.integration.IntegrationProperties;
import com.devarena.integration.dto.BindApplicationRequest;
import com.devarena.integration.mapper.IntegrationMapper;
import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.model.CheckFailure;
import com.devarena.integration.model.IntegrationContract;
import com.devarena.integration.model.IntegrationRecord;
import com.devarena.integration.model.IntegrationRecord.Status;
import com.devarena.integration.model.StudyRoomAction;
import com.devarena.integration.vo.IntegrationResponse;
import com.devarena.project.service.ProjectService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Profile("mysql")
public class IntegrationService {

    private final ProjectService projects;
    private final IntegrationMapper integrations;
    private final IntegrationProperties properties;
    private final ManifestProbe probe;
    private final TransactionTemplate transactions;

    public IntegrationService(ProjectService projects, IntegrationMapper integrations, IntegrationProperties properties,
                              ManifestProbe probe, TransactionTemplate transactions) {
        this.projects = projects;
        this.integrations = integrations;
        this.properties = properties;
        this.probe = probe;
        this.transactions = transactions;
    }

    public IntegrationResponse get(long projectId) {
        projects.get(projectId);
        return response(current(projectId));
    }

    public IntegrationResponse bind(long projectId, BindApplicationRequest request) {
        int port = properties.parsePort(request.baseUrl());
        return change(projectId, request.version(), current -> {
            if (current.port() != null && current.port() == port) {
                return current;
            }
            return new IntegrationRecord(projectId, current.version() + 1, port, Status.UNCHECKED,
                    null, null, null, null);
        });
    }

    public IntegrationResponse unbind(long projectId, int version) {
        return change(projectId, version, current -> current.port() == null
                ? current : IntegrationRecord.unbound(projectId, version + 1));
    }

    public IntegrationResponse check(long projectId, int version) {
        var project = projects.writable(projects.get(projectId));
        var target = requireVersion(projectId, version);
        if (target.port() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_NOT_BOUND", "请先绑定学员应用");
        }
        var contract = IntegrationContract.forScenario(project.getScenarioId(), project.getScenarioRevision());
        // 学员服务可能很慢。发请求时不持有数据库连接或项目锁，返回后再校验一次写入条件。
        long start = System.nanoTime();
        var result = probe.check(target.port(), contract);
        int elapsed = (int) TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        var checkedAt = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS);
        String manifest = result.manifest() == null ? null : LearnerHttpClient.JSON.writeValueAsString(result.manifest());
        return change(projectId, version, current -> new IntegrationRecord(projectId, version + 1, current.port(),
                result.errorCode() == null ? Status.CONNECTED : Status.FAILED,
                result.errorCode(), manifest, checkedAt, elapsed));
    }

    /** 验收启动前一次性确认所有必需能力，避免创建预约后才发现应用无法取消。 */
    public ApplicationManifest requireStudyRoomSuite(long projectId, int version) {
        return studyRoomTarget(projectId, version, StudyRoomAction.values()).manifest();
    }

    private record StudyRoomTarget(int port, ApplicationManifest manifest, IntegrationContract contract) {
    }

    private StudyRoomTarget studyRoomTarget(long projectId, int version, StudyRoomAction... required) {
        var project = projects.writable(projects.get(projectId));
        if (!"study-room".equals(project.getScenarioId())) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDY_ROOM_REQUIRED", "该项目不属于自习室场景");
        }
        var target = requireVersion(projectId, version);
        if (target.status() != Status.CONNECTED) {
            throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_NOT_CONNECTED", "请先绑定学员应用并通过连接检查");
        }
        var saved = manifest(target);
        for (var action : required) {
            if (!saved.capabilities().contains(action.name())) {
                throw new ApiException(HttpStatus.CONFLICT, "CAPABILITY_NOT_DECLARED", "已连接应用未声明业务能力 " + action.name());
            }
        }
        var contract = IntegrationContract.forScenario(project.getScenarioId(), project.getScenarioRevision());
        return new StudyRoomTarget(target.port(), saved, contract);
    }

    /** 业务操作只复核绑定，不更新上次手动连接检查的快照，也不自动切换应用。 */
    int studyRoomPort(long projectId, int version, StudyRoomAction action) {
        var target = studyRoomTarget(projectId, version, action);
        var saved = target.manifest();
        var live = probe.check(target.port(), target.contract());
        if (live.errorCode() == CheckFailure.CHECK_TIMEOUT) {
            throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "APPLICATION_TIMEOUT", "复核学员应用清单超时，未发起业务请求");
        }
        if (live.errorCode() == CheckFailure.CONNECTION_FAILED) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "APPLICATION_UNAVAILABLE", "无法连接学员应用，未发起业务请求");
        }
        if (live.errorCode() != null || !saved.applicationVersion().equals(live.manifest().applicationVersion())
                || !Objects.equals(saved.bookingWindow(), live.manifest().bookingWindow())
                || !Set.copyOf(saved.capabilities()).equals(Set.copyOf(live.manifest().capabilities()))) {
            throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_RECHECK_REQUIRED",
                    "应用清单已变化或不再有效，请重新执行连接检查");
        }
        requireUnchanged(projectId, version);
        return target.port();
    }

    void requireUnchanged(long projectId, int version) {
        projects.writable(projects.get(projectId));
        requireVersion(projectId, version);
    }

    private IntegrationResponse change(long projectId, int version, UnaryOperator<IntegrationRecord> operation) {
        return transactions.execute(tx -> {
            projects.lockWritable(projectId);
            var current = requireVersion(projectId, version);
            var next = operation.apply(current);
            if (next.version() != current.version()) {
                integrations.save(next);
                projects.touch(projectId);
            }
            return response(next);
        });
    }

    private IntegrationRecord requireVersion(long projectId, int expected) {
        var current = current(projectId);
        if (current.version() != expected) {
            throw new ApiException(HttpStatus.CONFLICT, "INTEGRATION_VERSION_CONFLICT", "接入信息已更新，请刷新后重试");
        }
        return current;
    }

    private IntegrationRecord current(long projectId) {
        var saved = integrations.find(projectId);
        return saved == null ? IntegrationRecord.unbound(projectId, 0) : saved;
    }

    private IntegrationResponse response(IntegrationRecord item) {
        return new IntegrationResponse(item.projectId(), item.version(),
                item.port() == null ? null : IntegrationProperties.baseUrl(item.port()), item.status(), item.errorCode(),
                item.errorCode() == null ? null : item.errorCode().message(),
                item.checkedAt() == null ? null : item.checkedAt().toInstant(ZoneOffset.UTC), item.durationMs(),
                item.manifest() == null ? null : manifest(item));
    }

    private ApplicationManifest manifest(IntegrationRecord item) {
        return ManifestProbe.MANIFEST.readValue(item.manifest());
    }
}

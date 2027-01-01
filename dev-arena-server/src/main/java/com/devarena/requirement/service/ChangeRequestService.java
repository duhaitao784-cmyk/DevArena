package com.devarena.requirement.service;

import java.time.ZoneOffset;
import java.util.List;

import com.devarena.acceptance.BookingWindowRules;
import com.devarena.clienttask.ClientTaskMapper;
import com.devarena.common.exception.ApiException;
import com.devarena.conversation.mapper.ChatMessageMapper;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.dto.CreateChangeRequest;
import com.devarena.requirement.dto.ReviewRequirementRequest;
import com.devarena.requirement.entity.RequirementChangeRequest;
import com.devarena.requirement.entity.RequirementChangeRequest.Status;
import com.devarena.requirement.mapper.RequirementChangeRequestMapper;
import com.devarena.requirement.model.RequirementContent;
import com.devarena.requirement.vo.ChangeRequestResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
public class ChangeRequestService {

    private final ProjectService projects;
    private final RequirementService requirements;
    private final RequirementChangeRequestMapper requests;
    private final ChatMessageMapper messages;
    private final BookingWindowRules rules;
    private final ClientTaskMapper tasks;

    public ChangeRequestService(ProjectService projects, RequirementService requirements,
                                RequirementChangeRequestMapper requests, ChatMessageMapper messages,
                                BookingWindowRules rules, ClientTaskMapper tasks) {
        this.projects = projects;
        this.requirements = requirements;
        this.requests = requests;
        this.messages = messages;
        this.rules = rules;
        this.tasks = tasks;
    }

    public List<ChangeRequestResponse> list(long projectId, Long requirementId, Status status, int offset, int limit) {
        if (requirementId == null) {
            projects.get(projectId);
        } else {
            requirements.detail(projectId, requirementId);
        }
        return requests.list(projectId, requirementId, status, offset, limit).stream().map(this::response).toList();
    }

    public ChangeRequestResponse detail(long projectId, long id) {
        projects.get(projectId);
        return response(require(projectId, id));
    }

    @Transactional
    public ChangeRequestResponse create(long projectId, CreateChangeRequest request) {
        var project = projects.lockWritable(projectId);
        var current = requirements.confirmed(projectId, request.requirementId(), request.version());
        requirements.checkNoPendingChange(current.id());
        var content = RequirementContent.revise(current, request.title(), request.description(), request.kind());
        verifyEvidence(projectId, request.sourceMessageId(), request.sourceQuote());

        var row = new RequirementChangeRequest();
        var change = request.bookingWindowChange();
        if (change != null) {
            rules.validate(project, content.kind(), change);
            if (requests.hasPendingWindow(projectId)) {
                throw new ApiException(HttpStatus.CONFLICT, "WINDOW_CHANGE_PENDING",
                        "本项目已有预约上限变更待审核，请先处理该申请");
            }
            row.setWindowBaseChangeId(change.baseChangeId());
            row.setWindowFromDays(change.fromDays());
            row.setWindowToDays(change.toDays());
            // 只在项目锁内按完整的规则来源和前后值关联，客户端不能指定或跨项目冒领任务。
            row.setClientTaskId(tasks.matching(projectId, change.baseChangeId(), change.fromDays(), change.toDays()));
        }
        row.setProjectId(projectId);
        row.setRequirementId(current.id());
        row.setBaseVersion(current.version());
        row.setProposedTitle(content.title());
        row.setProposedDescription(content.description());
        row.setProposedKind(content.kind());
        row.setReason(request.reason().strip());
        row.setImpact(request.impact().strip());
        row.setSourceMessageId(request.sourceMessageId());
        row.setSourceQuote(request.sourceQuote());
        row.setStatus(Status.PENDING);
        requests.insert(row);
        projects.touch(projectId);
        return response(require(projectId, row.getId()));
    }

    @Transactional
    public ChangeRequestResponse approve(long projectId, long id, ReviewRequirementRequest request) {
        return decide(projectId, id, Status.APPROVED, request);
    }

    @Transactional
    public ChangeRequestResponse reject(long projectId, long id, ReviewRequirementRequest request) {
        return decide(projectId, id, Status.REJECTED, request);
    }

    private ChangeRequestResponse decide(long projectId, long id, Status decision, ReviewRequirementRequest request) {
        var project = projects.lockWritable(projectId);
        var row = require(projectId, id);
        if (row.getStatus() != Status.PENDING) {
            throw alreadyDecided();
        }
        if (!row.getBaseVersion().equals(request.version())) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_VERSION_CONFLICT", "请核对申请所依据的需求版本");
        }
        var current = requirements.confirmed(projectId, row.getRequirementId(), row.getBaseVersion());
        String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().strip();
        Integer appliedVersion = null;
        if (decision == Status.APPROVED) {
            if (row.windowChange() != null) {
                rules.validate(project, row.getProposedKind(), row.windowChange());
            }
            // 只应用已送审的内容，写入新快照后才能把申请关联到该版本。
            var updated = requirements.updateContent(current, proposed(row), row.getReason());
            appliedVersion = updated.version();
        } else {
            if (reason == null) {
                throw ApiException.invalid("请说明驳回变更申请的原因");
            }
            projects.touch(projectId);
        }
        if (requests.decide(projectId, id, row.getBaseVersion(), decision, reason, appliedVersion) != 1) {
            throw alreadyDecided();
        }
        return response(require(projectId, id));
    }

    private void verifyEvidence(long projectId, Long messageId, String quote) {
        if (messageId == null && quote == null) {
            return;
        }
        if (messageId == null || quote == null || quote.isBlank()) {
            throw ApiException.invalid("请同时提供来源消息 ID 和甲方原话");
        }
        String answer = messages.answer(projectId, messageId);
        if (answer == null || !answer.contains(quote)) {
            throw ApiException.invalid("引文必须来自本项目指定的甲方回答");
        }
    }

    private RequirementChangeRequest require(long projectId, long id) {
        var row = requests.detail(projectId, id);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CHANGE_REQUEST_NOT_FOUND", "项目中没有该变更申请");
        }
        return row;
    }

    private ApiException alreadyDecided() {
        return new ApiException(HttpStatus.CONFLICT, "CHANGE_REQUEST_DECIDED", "变更申请已经处理，请刷新后查看结果");
    }

    private RequirementContent proposed(RequirementChangeRequest row) {
        return new RequirementContent(row.getProposedTitle(), row.getProposedDescription(), row.getProposedKind());
    }

    private ChangeRequestResponse response(RequirementChangeRequest row) {
        var base = requirements.readSnapshot(row.getBaseSnapshot());
        var before = new RequirementContent(base.title(), base.description(), base.kind());
        return new ChangeRequestResponse(row.getId(), row.getProjectId(), row.getRequirementId(),
                row.getBaseVersion(), row.getStatus(), before, proposed(row), row.getReason(), row.getImpact(),
                row.getSourceMessageId(), row.getSourceQuote(), row.getSourceSessionId(), row.getSourceSequenceNo(),
                row.getDecisionReason(), row.getAppliedVersion(), row.getCreatedAt().toInstant(ZoneOffset.UTC),
                row.getDecidedAt() == null ? null : row.getDecidedAt().toInstant(ZoneOffset.UTC), row.windowChange(),
                row.getClientTaskId());
    }
}

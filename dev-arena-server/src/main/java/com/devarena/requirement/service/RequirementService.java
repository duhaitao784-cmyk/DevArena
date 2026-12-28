package com.devarena.requirement.service;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;

import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.orchestration.AgentRegistry;
import com.devarena.conversation.entity.Conversation;
import com.devarena.conversation.mapper.ConversationMapper;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.dto.ReviewRequirementRequest;
import com.devarena.requirement.dto.UpdateRequirementRequest;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.entity.Requirement.Status;
import com.devarena.requirement.entity.RequirementChange;
import com.devarena.requirement.entity.RequirementChange.ChangeType;
import com.devarena.requirement.mapper.RequirementChangeMapper;
import com.devarena.requirement.mapper.RequirementChangeRequestMapper;
import com.devarena.requirement.mapper.RequirementMapper;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.RequirementCandidate;
import com.devarena.requirement.model.RequirementContent;
import com.devarena.requirement.model.RequirementDocument;
import com.devarena.requirement.vo.ExtractionResponse;
import com.devarena.requirement.vo.RequirementAnswer;
import com.devarena.requirement.vo.RequirementChangeResponse;
import com.devarena.requirement.vo.RequirementComparisonResponse;
import com.devarena.requirement.vo.RequirementResponse;
import com.devarena.requirement.vo.RequirementSummaryResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class RequirementService {

    private final ProjectService projects;
    private final ConversationMapper conversations;
    private final RequirementMapper requirements;
    private final RequirementChangeMapper changes;
    private final RequirementChangeRequestMapper changeRequests;
    private final ObjectMapper json;
    private final RequirementAnalystAgent analyst;

    public RequirementService(ProjectService projects, ConversationMapper conversations,
                              RequirementMapper requirements, RequirementChangeMapper changes,
                              RequirementChangeRequestMapper changeRequests, ObjectMapper json, AgentRegistry agents) {
        this.projects = projects;
        this.conversations = conversations;
        this.requirements = requirements;
        this.changes = changes;
        this.changeRequests = changeRequests;
        this.json = json;
        this.analyst = agents.require(RequirementAnalystAgent.ROLE);
    }

    /** 查询归档项目也允许，模型调用期间不占用数据库事务。 */
    public RequirementAnswer ask(long projectId, String question, ExecutionTrace trace) {
        projects.get(projectId);
        trace.bind(projectId, null, null);
        return analyst.ask(projectId, question, trace.begin(RequirementAnalystAgent.ROLE, Operation.ASK_REQUIREMENTS));
    }

    public List<RequirementResponse> list(long projectId, Status status, int offset, int limit) {
        projects.get(projectId);
        return requirements.list(projectId, status, offset, limit);
    }

    @Transactional(readOnly = true)
    public RequirementSummaryResponse summary(long projectId, String sessionId) {
        projects.get(projectId);
        var progress = sessionId == null ? null : requirements.sessionProgress(projectId, sessionId);
        if (sessionId != null && progress == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "项目中没有该会话");
        }
        var counts = new EnumMap<Status, Long>(Status.class);
        for (var status : Status.values()) {
            counts.put(status, 0L);
        }
        for (var row : requirements.statusCounts(projectId)) {
            counts.put(row.status(), row.amount());
        }
        return new RequirementSummaryResponse(projectId, counts, InterviewBatch.MESSAGE_LIMIT / 2, progress);
    }

    public RequirementResponse detail(long projectId, long id) {
        projects.get(projectId);
        return require(projectId, id);
    }

    @Transactional(readOnly = true)
    public String document(long projectId) {
        var project = projects.get(projectId);
        return RequirementDocument.render(project, requirements.confirmedEntries(projectId));
    }

    public List<RequirementChangeResponse> history(long projectId, long id, int offset, int limit) {
        detail(projectId, id);
        return changes.list(projectId, id, offset, limit).stream().map(this::snapshot).toList();
    }

    public RequirementChangeResponse version(long projectId, long id, int version) {
        detail(projectId, id);
        return requireVersion(projectId, id, version);
    }

    public RequirementComparisonResponse compare(long projectId, long id, int fromVersion, int toVersion) {
        if (fromVersion >= toVersion) {
            throw ApiException.invalid("起始版本必须小于目标版本");
        }
        detail(projectId, id);
        return RequirementComparisonResponse.between(id, requireVersion(projectId, id, fromVersion),
                requireVersion(projectId, id, toVersion));
    }

    private RequirementChangeResponse requireVersion(long projectId, long id, int version) {
        var change = changes.version(projectId, id, version);
        if (change == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REQUIREMENT_VERSION_NOT_FOUND", "该需求没有指定的版本");
        }
        return snapshot(change);
    }

    private RequirementChangeResponse snapshot(RequirementChange change) {
        return new RequirementChangeResponse(change.getVersion(), change.getChangeType(),
                change.getReason(), json.readTree(change.getSnapshot()),
                change.getCreatedAt().toInstant(ZoneOffset.UTC), change.getChangeRequestId());
    }

    private RequirementResponse require(long projectId, long id) {
        var requirement = requirements.detail(projectId, id);
        if (requirement == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REQUIREMENT_NOT_FOUND", "项目中没有该需求");
        }
        return requirement;
    }

    @Transactional
    public RequirementResponse updateDraft(long projectId, long id, UpdateRequirementRequest request) {
        var current = forWrite(projectId, id, request.version());
        requireDraft(current);
        var content = RequirementContent.revise(current, request.title(), request.description(), request.kind());
        return updateContent(current, content, request.reason());
    }

    @Transactional
    public RequirementResponse review(long projectId, long id, Status target, ReviewRequirementRequest request) {
        var current = forWrite(projectId, id, request.version());
        if (target == Status.DRAFT) {
            if (current.status() == Status.DRAFT) {
                throw new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_STATUS_CONFLICT", "需求已经是草稿");
            }
            checkNoPendingChange(id);
        } else {
            requireDraft(current);
        }
        if (target != Status.CONFIRMED && (request.reason() == null || request.reason().isBlank())) {
            throw ApiException.invalid("驳回或重新打开需求时请填写原因");
        }
        ChangeType type = switch (target) {
            case CONFIRMED -> ChangeType.CONFIRMED;
            case REJECTED -> ChangeType.REJECTED;
            case DRAFT -> ChangeType.REOPENED;
        };
        int affected = requirements.changeStatus(current, target);
        return finishChange(current, affected, type, request.reason());
    }

    private RequirementResponse forWrite(long projectId, long id, int version) {
        projects.lockWritable(projectId);
        return currentVersion(projectId, id, version);
    }

    private RequirementResponse currentVersion(long projectId, long id, int version) {
        var current = require(projectId, id);
        if (current.version() != version) {
            throw versionConflict();
        }
        return current;
    }

    /** 变更申请和用例关联在同一事务内先锁定项目，再核对已确认版本及其历史快照。 */
    public RequirementResponse confirmed(long projectId, long id, int version) {
        var current = currentVersion(projectId, id, version);
        if (current.status() != Status.CONFIRMED) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_STATUS_CONFLICT", "该操作只适用于已确认的需求");
        }
        var base = changes.version(projectId, id, version);
        if (base == null || !current.equals(readSnapshot(base.getSnapshot()))) {
            throw incompleteHistory();
        }
        return current;
    }

    RequirementResponse readSnapshot(String snapshot) {
        try {
            return json.readValue(snapshot, RequirementResponse.class);
        } catch (JacksonException ex) {
            throw incompleteHistory();
        }
    }

    private ApiException incompleteHistory() {
        return new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_HISTORY_INCOMPLETE",
                "需求历史快照缺失或不一致，请先核对版本记录");
    }

    void checkNoPendingChange(long id) {
        if (changeRequests.hasPending(id)) {
            throw new ApiException(HttpStatus.CONFLICT, "CHANGE_REQUEST_PENDING", "请先处理该需求的待审变更申请");
        }
    }

    RequirementResponse updateContent(RequirementResponse current, RequirementContent content, String reason) {
        int affected = requirements.updateContent(current, content);
        return finishChange(current, affected, ChangeType.UPDATED, reason);
    }

    private void requireDraft(RequirementResponse current) {
        if (current.status() != Status.DRAFT) {
            throw new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_STATUS_CONFLICT",
                    "仅能修改、确认或驳回草稿，请先重新打开需求");
        }
    }

    private ApiException versionConflict() {
        return new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_VERSION_CONFLICT", "需求版本已变化，请刷新后重新核对");
    }

    private RequirementResponse finishChange(RequirementResponse current, int affected, ChangeType type, String reason) {
        if (affected != 1) {
            throw versionConflict();
        }
        // 重新读取数据库生成的版本和修改时间，使响应与历史快照完全一致。
        var updated = require(current.projectId(), current.id());
        recordChange(updated, type, reason);
        projects.touch(current.projectId());
        return updated;
    }

    private void recordChange(RequirementResponse requirement, ChangeType type, String reason) {
        var change = new RequirementChange();
        change.setRequirementId(requirement.id());
        change.setVersion(requirement.version());
        change.setChangeType(type);
        change.setReason(reason == null || reason.isBlank() ? null : reason.strip());
        change.setSnapshot(json.writeValueAsString(requirement));
        changes.insert(change);
    }

    /** 进度、草稿和第一版快照在同一事务内提交。模型返回空数组也要记住已处理的问答。 */
    @Transactional
    public ExtractionResponse saveDrafts(Conversation conversation, InterviewBatch batch,
                                         List<RequirementCandidate> candidates) {
        long projectId = conversation.getProjectId();
        projects.lockWritable(projectId);
        if (conversations.advanceExtraction(conversation.getId(), batch.previous(), batch.through()) != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "EXTRACTION_CONFLICT", "本批问答已处理，请刷新需求列表");
        }
        var created = insertNew(projectId, candidates);
        for (var draft : created) {
            recordChange(draft, ChangeType.CREATED, null);
        }
        if (!created.isEmpty()) {
            projects.touch(projectId);
        }
        // 也要算上模型处理期间新提交的问答，进度仍只推进到本批最后一条消息。
        boolean hasMore = conversations.hasMessagesAfter(conversation.getId(), batch.through());
        return new ExtractionResponse(conversation.getSessionId(), batch.turns().size(), batch.through(),
                hasMore, candidates.size() - created.size(), created);
    }

    private List<RequirementResponse> insertNew(long projectId, List<RequirementCandidate> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        var quotes = candidates.stream().map(RequirementCandidate::sourceQuote).distinct().toList();
        var seen = new HashSet<>(requirements.existingQuotes(projectId, quotes));
        var ids = new ArrayList<Long>();
        for (var candidate : candidates) {
            if (!seen.add(candidate.sourceQuote())) {
                continue;
            }
            var draft = new Requirement();
            draft.setProjectId(projectId);
            draft.setSourceMessageId(candidate.sourceMessageId());
            draft.setSourceQuote(candidate.sourceQuote());
            draft.setKind(candidate.kind());
            draft.setTitle(candidate.title());
            draft.setDescription(candidate.description());
            draft.setStatus(Status.DRAFT);
            draft.setVersion(1);
            requirements.insert(draft);
            ids.add(draft.getId());
        }
        return ids.isEmpty() ? List.of() : requirements.created(projectId, ids);
    }
}

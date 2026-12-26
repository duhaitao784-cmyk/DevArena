package com.devarena.requirement.service;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.devarena.common.exception.ApiException;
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
import com.devarena.requirement.mapper.RequirementMapper;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.RequirementCandidate;
import com.devarena.requirement.vo.ExtractionResponse;
import com.devarena.requirement.vo.RequirementChangeResponse;
import com.devarena.requirement.vo.RequirementResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class RequirementService {

    private final ProjectService projects;
    private final ConversationMapper conversations;
    private final RequirementMapper requirements;
    private final RequirementChangeMapper changes;
    private final ObjectMapper json;

    public RequirementService(ProjectService projects, ConversationMapper conversations,
                              RequirementMapper requirements, RequirementChangeMapper changes, ObjectMapper json) {
        this.projects = projects;
        this.conversations = conversations;
        this.requirements = requirements;
        this.changes = changes;
        this.json = json;
    }

    public List<RequirementResponse> list(long projectId, Status status, int offset, int limit) {
        projects.get(projectId);
        return requirements.list(projectId, status, offset, limit);
    }

    public RequirementResponse detail(long projectId, long id) {
        projects.get(projectId);
        return require(projectId, id);
    }

    public List<RequirementChangeResponse> history(long projectId, long id, int offset, int limit) {
        detail(projectId, id);
        return changes.list(projectId, id, offset, limit).stream()
                .map(change -> new RequirementChangeResponse(change.getVersion(), change.getChangeType(),
                        change.getReason(), json.readTree(change.getSnapshot()),
                        change.getCreatedAt().toInstant(ZoneOffset.UTC)))
                .toList();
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
        String title = request.title() == null ? current.title() : request.title().strip();
        String description = request.description() == null ? current.description() : request.description().strip();
        var kind = request.kind() == null ? current.kind() : request.kind();
        if (title.isBlank() || description.isBlank()) {
            throw ApiException.invalid("需求标题和描述不能为空");
        }
        if (title.equals(current.title()) && description.equals(current.description()) && kind == current.kind()) {
            throw ApiException.invalid("请至少修改标题、描述或需求类型中的一项");
        }
        int affected = requirements.updateDraft(current, title, description, kind);
        return finishChange(current, affected, ChangeType.UPDATED, request.reason());
    }

    @Transactional
    public RequirementResponse review(long projectId, long id, Status target, ReviewRequirementRequest request) {
        var current = forWrite(projectId, id, request.version());
        if (target == Status.DRAFT) {
            if (current.status() == Status.DRAFT) {
                throw new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_STATUS_CONFLICT", "需求已经是草稿");
            }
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
        var current = require(projectId, id);
        if (current.version() != version) {
            throw versionConflict();
        }
        return current;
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

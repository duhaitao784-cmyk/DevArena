package com.devarena.requirement.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.conversation.entity.Conversation;
import com.devarena.conversation.mapper.ConversationMapper;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.entity.RequirementChange;
import com.devarena.requirement.mapper.RequirementChangeMapper;
import com.devarena.requirement.mapper.RequirementMapper;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.model.RequirementCandidate;
import com.devarena.requirement.vo.ExtractionResponse;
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

    public List<RequirementResponse> list(long projectId, Requirement.Status status, int offset, int limit) {
        projects.get(projectId);
        return requirements.list(projectId, status, offset, limit);
    }

    public RequirementResponse detail(long projectId, long id) {
        projects.get(projectId);
        var requirement = requirements.detail(projectId, id);
        if (requirement == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REQUIREMENT_NOT_FOUND", "项目中没有该需求");
        }
        return requirement;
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
            var change = new RequirementChange();
            change.setRequirementId(draft.id());
            change.setVersion(draft.version());
            change.setChangeType(RequirementChange.ChangeType.CREATED);
            change.setSnapshot(json.writeValueAsString(draft));
            changes.insert(change);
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
            draft.setStatus(Requirement.Status.DRAFT);
            draft.setVersion(1);
            requirements.insert(draft);
            ids.add(draft.getId());
        }
        return ids.isEmpty() ? List.of() : requirements.created(projectId, ids);
    }
}

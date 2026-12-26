package com.devarena.requirement.service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.requirement.RequirementEvidence;
import com.devarena.agent.requirement.RequirementExtractor;
import com.devarena.common.exception.ApiException;
import com.devarena.conversation.mapper.ChatMessageMapper;
import com.devarena.conversation.service.ConversationService;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.model.InterviewBatch;
import com.devarena.requirement.vo.ExtractionResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class RequirementExtractionService {

    private final ProjectService projects;
    private final ConversationService conversations;
    private final ChatMessageMapper messages;
    private final RequirementExtractor extractor;
    private final RequirementService requirements;
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public RequirementExtractionService(ProjectService projects, ConversationService conversations,
                                        ChatMessageMapper messages, RequirementExtractor extractor,
                                        RequirementService requirements) {
        this.projects = projects;
        this.conversations = conversations;
        this.messages = messages;
        this.extractor = extractor;
        this.requirements = requirements;
    }

    public ExtractionResponse extract(long projectId, String sessionId) {
        if (!active.add(sessionId)) {
            throw new ApiException(HttpStatus.CONFLICT, "EXTRACTION_BUSY", "该会话正在提取需求，请稍后再试");
        }
        try {
            projects.writable(projects.get(projectId));
            var conversation = conversations.get(projectId, sessionId);
            long previous = conversation.getExtractedThrough();
            var rows = messages.listAfter(conversation.getId(), previous, InterviewBatch.MESSAGE_LIMIT);
            var batch = InterviewBatch.from(previous, rows);
            if (batch.turns().isEmpty()) {
                return new ExtractionResponse(sessionId, 0, previous, false, 0, List.of());
            }
            // 模型调用期间不持有数据库事务，聊天可以继续追加消息。
            var candidates = extractor.extract(batch.turns());
            RequirementEvidence.verify(batch.turns(), candidates);
            return requirements.saveDrafts(conversation, batch, candidates);
        } finally {
            active.remove(sessionId);
        }
    }
}

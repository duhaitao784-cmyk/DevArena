package com.devarena.requirement.service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.agent.requirement.RequirementAnalystAgent;
import com.devarena.common.exception.ApiException;
import com.devarena.conversation.mapper.ChatMessageMapper;
import com.devarena.conversation.service.ConversationService;
import com.devarena.orchestration.AgentRegistry;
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
    private final RequirementAnalystAgent analyst;
    private final RequirementService requirements;
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public RequirementExtractionService(ProjectService projects, ConversationService conversations,
                                        ChatMessageMapper messages, AgentRegistry agents,
                                        RequirementService requirements) {
        this.projects = projects;
        this.conversations = conversations;
        this.messages = messages;
        this.analyst = agents.require(RequirementAnalystAgent.ROLE);
        this.requirements = requirements;
    }

    public ExtractionResponse extract(long projectId, String sessionId) {
        return extractThrough(projectId, sessionId, Long.MAX_VALUE);
    }

    /** 联合采访只处理到本轮已提交的回答，避免意外读取并发追加的下一轮。每次最多一批。 */
    public ExtractionResponse extractThrough(long projectId, String sessionId, long through) {
        if (!active.add(sessionId)) {
            throw new ApiException(HttpStatus.CONFLICT, "EXTRACTION_BUSY", "该会话正在提取需求，请稍后再试");
        }
        try {
            projects.writable(projects.get(projectId));
            var conversation = conversations.get(projectId, sessionId);
            long previous = conversation.getExtractedThrough();
            if (previous >= through) {
                return new ExtractionResponse(sessionId, 0, previous,
                        conversations.hasPendingExtraction(conversation), 0, List.of());
            }
            int limit = (int) Math.min(InterviewBatch.MESSAGE_LIMIT, through - previous);
            var rows = messages.listAfter(conversation.getId(), previous, limit);
            var batch = InterviewBatch.from(previous, rows);
            if (batch.turns().isEmpty()) {
                return new ExtractionResponse(sessionId, 0, previous, false, 0, List.of());
            }
            // 模型调用期间不持有数据库事务，聊天可以继续追加消息。
            var candidates = analyst.execute(batch);
            return requirements.saveDrafts(conversation, batch, candidates);
        } finally {
            active.remove(sessionId);
        }
    }
}

package com.devarena.conversation.service;

import java.util.List;
import java.util.UUID;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.conversation.entity.ChatMessage;
import com.devarena.conversation.entity.Conversation;
import com.devarena.conversation.mapper.ChatMessageMapper;
import com.devarena.conversation.mapper.ConversationMapper;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.vo.ConversationDetailResponse;
import com.devarena.conversation.vo.ConversationResponse;
import com.devarena.conversation.vo.MessageResponse;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.devarena.scenario.model.Scenario;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Profile("mysql")
public class ConversationService {

    private final ProjectService projects;
    private final ConversationMapper conversations;
    private final ChatMessageMapper messages;
    private final TransactionTemplate transactions;

    public ConversationService(ProjectService projects, ConversationMapper conversations,
                               ChatMessageMapper messages, TransactionTemplate transactions) {
        this.projects = projects;
        this.conversations = conversations;
        this.messages = messages;
        this.transactions = transactions;
    }

    @Transactional
    public Conversation create(long projectId, String title) {
        if (title != null && title.isBlank()) {
            throw ApiException.invalid("会话标题不能为空白");
        }
        projects.lockWritable(projectId);
        var conversation = insert(projectId, UUID.randomUUID().toString(), title == null ? null : title.strip());
        return conversations.selectById(conversation.getId());
    }

    public List<Conversation> list(long projectId, int offset, int limit) {
        projects.get(projectId);
        return conversations.listRecent(projectId, offset, limit);
    }

    public Conversation get(long projectId, String sessionId) {
        var conversation = conversations.findBySessionId(sessionId);
        if (conversation == null || conversation.getProjectId() != projectId) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONVERSATION_NOT_FOUND", "项目中没有该会话");
        }
        return conversation;
    }

    @Transactional
    public Conversation rename(long projectId, String sessionId, String title) {
        projects.lockWritable(projectId);
        var conversation = get(projectId, sessionId);
        conversations.rename(conversation.getId(), title.strip());
        projects.touch(projectId);
        return conversations.selectById(conversation.getId());
    }

    @Transactional(readOnly = true)
    public ConversationDetailResponse detail(long projectId, String sessionId, Long before, int limit) {
        var conversation = get(projectId, sessionId);
        // 从最新一条往前多取一条判断是否还有更早记录，返回时保持正序。
        var rows = before == null ? messages.latest(conversation.getId(), limit + 1)
                : messages.listBefore(conversation.getId(), before, limit + 1);
        var page = rows.subList(0, Math.min(limit, rows.size())).reversed();
        return new ConversationDetailResponse(ConversationResponse.from(conversation),
                page.stream().map(MessageResponse::from).toList(), rows.size() > limit);
    }

    public List<ChatMessage> messages(long projectId, String sessionId, long after, int limit) {
        var conversation = get(projectId, sessionId);
        return messages.listAfter(conversation.getId(), after, limit);
    }

    public boolean hasPendingExtraction(Conversation conversation) {
        return conversations.hasMessagesAfter(conversation.getId(), conversation.getExtractedThrough());
    }

    ChatSession bind(String sessionId, Long projectId, Scenario requested, Scenario defaultScenario) {
        Conversation existing = conversations.findBySessionId(sessionId);
        if (existing != null) {
            return resume(existing, projectId, requested);
        }
        try {
            // 兼容旧接口。自动创建的项目与首个会话要么一起提交，要么一起回滚。
            return transactions.execute(status -> {
                Project project = projectId == null
                        ? projects.createDefault(requested == null ? defaultScenario : requested)
                        : projects.lockWritable(projectId);
                checkScenario(project, requested);
                return session(insert(project.getId(), sessionId, null), project);
            });
        } catch (DuplicateKeyException ex) {
            // 并发首轮可能由另一请求先绑定。退出失败的事务后才能读到胜出的绑定。
            Conversation winner = conversations.findBySessionId(sessionId);
            if (winner == null) {
                throw ex;
            }
            return resume(winner, projectId, requested);
        }
    }

    private Conversation insert(long projectId, String sessionId, String title) {
        var conversation = new Conversation();
        conversation.setProjectId(projectId);
        conversation.setSessionId(sessionId);
        conversation.setTitle(title);
        conversations.insert(conversation);
        projects.touch(projectId);
        return conversation;
    }

    private ChatSession resume(Conversation conversation, Long projectId, Scenario requested) {
        if (projectId != null && !projectId.equals(conversation.getProjectId())) {
            throw ChatException.projectMismatch();
        }
        var project = projects.get(conversation.getProjectId());
        checkScenario(project, requested);
        return session(conversation, projects.writable(project));
    }

    private void checkScenario(Project project, Scenario requested) {
        if (requested != null && !project.getScenarioId().equals(requested.id())) {
            throw ChatException.scenarioMismatch();
        }
    }

    private ChatSession session(Conversation conversation, Project project) {
        return new ChatSession(conversation.getSessionId(), project.getScenarioId(),
                project.getId(), conversation.getId());
    }
}

package com.devarena.conversation.service;

import java.util.ArrayList;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.entity.ChatMessage;
import com.devarena.conversation.mapper.ChatMessageMapper;
import com.devarena.conversation.mapper.ConversationMapper;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.model.ChatTurn;
import com.devarena.project.service.ProjectService;
import com.devarena.scenario.model.Scenario;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
public class MySqlChatStore implements ChatStore {

    private final ConversationService sessions;
    private final ProjectService projects;
    private final ConversationMapper conversations;
    private final ChatMessageMapper messages;

    public MySqlChatStore(ConversationService sessions, ProjectService projects,
                          ConversationMapper conversations, ChatMessageMapper messages) {
        this.sessions = sessions;
        this.projects = projects;
        this.conversations = conversations;
        this.messages = messages;
    }

    @Override
    public ChatSession bind(String sessionId, Long projectId, Scenario requested, Scenario defaultScenario) {
        return sessions.bind(sessionId, projectId, requested, defaultScenario);
    }

    @Override
    public ChatTurn load(ChatSession session) {
        var rows = messages.latest(session.conversationId(), ChatTurn.HISTORY_LIMIT).reversed();
        if (rows.isEmpty()) {
            return ChatTurn.empty(session);
        }
        long last = rows.getLast().getSequenceNo();
        // 只向模型传递连续、完整的 USER/ASSISTANT 问答。历史查询仍允许查看异常数据。
        if (last % 2 != 0 || rows.size() != Math.min(last, ChatTurn.HISTORY_LIMIT)) {
            throw ChatException.incompleteHistory();
        }
        long expectedSequence = last - rows.size() + 1;
        var history = new ArrayList<Message>(rows.size());
        for (ChatMessage row : rows) {
            boolean user = expectedSequence % 2 == 1;
            var expectedRole = user ? ChatMessage.Role.USER : ChatMessage.Role.ASSISTANT;
            if (row.getSequenceNo() != expectedSequence || row.getRole() != expectedRole) {
                throw ChatException.incompleteHistory();
            }
            history.add(user ? new UserMessage(row.getContent()) : new AssistantMessage(row.getContent()));
            expectedSequence++;
        }
        return new ChatTurn(session, last, history);
    }

    @Override
    @Transactional
    public Long save(ChatTurn turn, String question, String answer) {
        var session = turn.session();
        long answerSequence = turn.lastSequence() + 2;
        // 调用模型期间项目可能被归档。只在提交时锁定项目并重新校验。
        projects.lockWritable(session.projectId());
        try {
            insert(session, turn.lastSequence() + 1, ChatMessage.Role.USER, question);
            insert(session, answerSequence, ChatMessage.Role.ASSISTANT, answer);
        } catch (DuplicateKeyException ex) {
            // 另一进程已基于同一段历史提交一轮。禁止把过期回答接到新历史后面。
            throw ChatException.busy();
        }
        conversations.touch(session.conversationId(), turn.lastSequence() == 0 ? firstTitle(question) : null);
        projects.touch(session.projectId());
        return answerSequence;
    }

    private String firstTitle(String question) {
        String title = question.replaceAll("(?U)\\s+", " ").strip();
        if (title.isEmpty()) {
            return null;
        }
        int length = 28;
        return title.codePointCount(0, title.length()) <= length ? title
                : title.substring(0, title.offsetByCodePoints(0, length)) + "…";
    }

    private void insert(ChatSession session, long sequence, ChatMessage.Role role, String content) {
        var message = new ChatMessage();
        message.setProjectId(session.projectId());
        message.setConversationId(session.conversationId());
        message.setSequenceNo(sequence);
        message.setRole(role);
        message.setContent(content);
        messages.insert(message);
    }
}

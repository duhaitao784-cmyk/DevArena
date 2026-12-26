package com.devarena.orchestration;

import com.devarena.common.exception.ApiException;
import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.service.ChatSessionService;
import com.devarena.conversation.vo.ChatResponse;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.orchestration.vo.InterviewResponse;
import com.devarena.orchestration.vo.InterviewResponse.AnalysisStatus;
import com.devarena.requirement.service.RequirementExtractionService;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

/** 固定两步，分别提交。两个角色之间只交接已绑定的会话和本次回答的序号。 */
@Service
@Profile("mysql")
public class InterviewOrchestrator {

    private final ChatSessionService sessions;
    private final ChatService chat;
    private final RequirementExtractionService extraction;

    public InterviewOrchestrator(ChatSessionService sessions, ChatService chat, RequirementExtractionService extraction) {
        this.sessions = sessions;
        this.chat = chat;
        this.extraction = extraction;
    }

    public InterviewResponse interview(ChatRequest request, ExecutionTrace trace) {
        var session = sessions.resolve(request.sessionId(), request.scenarioId(), request.projectId());
        var reply = chat.interview(session, request.message(), trace);
        var response = new ChatResponse(session, reply.content());
        Long through = reply.answerSequence();
        if (through == null) {
            return new InterviewResponse(response, null, AnalysisStatus.SKIPPED, null, null);
        }
        try {
            var result = extraction.extractThrough(session.projectId(), session.sessionId(), through, trace);
            // hasMore 还可能包含之后追加的问答。本次是否完成只取决于游标是否覆盖本轮。
            var status = result.extractedThrough() >= through ? AnalysisStatus.COMPLETED : AnalysisStatus.PENDING;
            return new InterviewResponse(response, through, status, result, null);
        } catch (ApiException ex) {
            trace.analysisFailed(ex.error().code());
            return new InterviewResponse(response, through, AnalysisStatus.FAILED, null, ex.error());
        } catch (DataAccessException | TransactionException ex) {
            var error = ApiException.databaseUnavailable(ex).error();
            trace.analysisFailed(error.code());
            return new InterviewResponse(response, through, AnalysisStatus.FAILED, null, error);
        }
    }
}

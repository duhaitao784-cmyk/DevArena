package com.devarena;

import java.util.List;

import com.devarena.common.exception.ChatException;
import com.devarena.conversation.dto.ChatRequest;
import com.devarena.conversation.model.ChatSession;
import com.devarena.conversation.service.ChatService;
import com.devarena.conversation.service.ChatSessionService;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionTrace;
import com.devarena.orchestration.InterviewOrchestrator;
import com.devarena.orchestration.vo.InterviewResponse.AnalysisStatus;
import com.devarena.requirement.service.RequirementExtractionService;
import com.devarena.requirement.vo.ExtractionResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InterviewOrchestratorTest {

    private final ChatSessionService sessions = mock(ChatSessionService.class);
    private final ChatService chat = mock(ChatService.class);
    private final RequirementExtractionService extraction = mock(RequirementExtractionService.class);
    private final InterviewOrchestrator workflow = new InterviewOrchestrator(sessions, chat, extraction);
    private final ExecutionTrace trace = TestExecutions.trace(Operation.INTERVIEW);
    private final ChatRequest request = new ChatRequest("interview", null, null, "营业时间？");
    private final ChatSession session = new ChatSession("interview", "study-room", 3L, 7L);

    @BeforeEach
    void bindSession() {
        when(sessions.resolve("interview", null, null)).thenReturn(session);
    }

    @Test
    void completedUsesThisAnswerEvenIfLaterMessagesArePending() {
        when(chat.interview(session, request.message(), trace))
                .thenReturn(new ChatService.InterviewReply("8 点开门", 4L));
        when(extraction.extractThrough(3L, "interview", 4L, trace))
                .thenReturn(new ExtractionResponse("interview", 2, 4L, true, 0, List.of()));

        var response = workflow.interview(request, trace);

        assertThat(response.analysisStatus()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(response.answerSequence()).isEqualTo(4);
        assertThat(response.extraction().hasMore()).isTrue();
        assertThat(response.analysisError()).isNull();
    }

    @Test
    void databaseFailureAfterCommitKeepsTheAnswerAndHidesPrivateDetails() {
        when(chat.interview(session, request.message(), trace))
                .thenReturn(new ChatService.InterviewReply("8 点开门", 2L));
        when(extraction.extractThrough(3L, "interview", 2L, trace))
                .thenThrow(new DataAccessResourceFailureException("private SQL"));

        var response = workflow.interview(request, trace);

        assertThat(response.chat().content()).isEqualTo("8 点开门");
        assertThat(response.analysisStatus()).isEqualTo(AnalysisStatus.FAILED);
        assertThat(response.analysisError().code()).isEqualTo("DATABASE_UNAVAILABLE");
        assertThat(response.analysisError().message()).doesNotContain("private SQL");
        assertThat(response.extraction()).isNull();
    }

    @Test
    void rejectedChatDoesNotStartAnalysis() {
        when(chat.interview(session, request.message(), trace)).thenThrow(ChatException.busy());
        assertThatThrownBy(() -> workflow.interview(request, trace)).isInstanceOfSatisfying(ChatException.class,
                ex -> assertThat(ex.error().code()).isEqualTo("SESSION_BUSY"));
        verifyNoInteractions(extraction);
    }
}

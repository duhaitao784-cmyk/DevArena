package com.devarena.review;

import com.devarena.review.ProjectReview.Changes;
import com.devarena.review.ProjectReview.History;
import com.devarena.review.ProjectReview.Interviews;
import com.devarena.review.ProjectReview.Requirements;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 只聚合项目内的事实，不读对话正文、申请理由或学员预约信息。 */
@Mapper
public interface ProjectReviewMapper {

    // 通过会话和相邻序号配对。模型调用、分析重试和空会话都不能增加访谈轮数。
    String TURNS = """
            FROM message a
            JOIN conversation c ON c.project_id = a.project_id AND c.id = a.conversation_id
            JOIN message q ON q.project_id = a.project_id AND q.conversation_id = a.conversation_id
                          AND q.sequence_no = a.sequence_no - 1 AND q.role = 'USER'
            WHERE a.project_id = #{projectId} AND a.role = 'ASSISTANT' AND MOD(a.sequence_no, 2) = 0
            """;

    @Select("""
            SELECT COUNT(DISTINCT c.id) AS conversations, COUNT(*) AS turns,
                   COUNT(CASE WHEN a.sequence_no <= c.extracted_through THEN 1 END) AS analyzed,
                   COUNT(CASE WHEN a.sequence_no > c.extracted_through THEN 1 END) AS pending
            """ + TURNS)
    Interviews interviews(long projectId);

    record PendingTurn(String sessionId, long answerSequence) {
    }

    @Select("SELECT c.session_id, a.sequence_no AS answer_sequence " + TURNS
            + " AND a.sequence_no > c.extracted_through ORDER BY a.id LIMIT 1")
    PendingTurn firstPending(long projectId);

    @Select("""
            SELECT COUNT(*) AS total,
                   COUNT(CASE WHEN status = 'DRAFT' THEN 1 END) AS drafts,
                   COUNT(CASE WHEN status = 'CONFIRMED' THEN 1 END) AS confirmed,
                   COUNT(CASE WHEN status = 'REJECTED' THEN 1 END) AS rejected,
                   COUNT(CASE WHEN status = 'CONFIRMED' AND source_message_id IS NOT NULL
                              AND source_quote IS NOT NULL THEN 1 END) AS confirmed_with_source
              FROM requirement WHERE project_id = #{projectId}
            """)
    Requirements requirements(long projectId);

    @Select("""
            SELECT COUNT(*) AS total,
                   COUNT(CASE WHEN status = 'PENDING' THEN 1 END) AS pending,
                   COUNT(CASE WHEN status = 'APPROVED' THEN 1 END) AS approved,
                   COUNT(CASE WHEN status = 'REJECTED' THEN 1 END) AS rejected
              FROM requirement_change_request WHERE project_id = #{projectId}
            """)
    Changes changes(long projectId);

    @Select("""
            SELECT (SELECT COUNT(*) FROM acceptance_run WHERE project_id = #{projectId}) AS acceptance_runs,
                   (SELECT COUNT(*) FROM incident_run WHERE project_id = #{projectId}) AS incident_runs,
                   (SELECT COUNT(*) FROM acceptance_run WHERE project_id = #{projectId}
                           AND cleanup_status = 'REVIEW_REQUIRED') AS acceptance_cleanup_reviews,
                   (SELECT COUNT(*) FROM incident_run WHERE project_id = #{projectId}
                           AND cleanup_status = 'REVIEW_REQUIRED') AS incident_cleanup_reviews
            """)
    History history(long projectId);
}

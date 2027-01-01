package com.devarena.clienttask;

import java.time.LocalDateTime;
import java.util.List;

import com.devarena.requirement.entity.RequirementChangeRequest.Status;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ClientTaskMapper {

    record Row(long id, long projectId, String kind, String title, String message, long baseChangeId,
               int fromDays, int toDays, String baselineRunId, String deliveredRunId,
               LocalDateTime createdAt, LocalDateTime deliveredAt, String sessionId, boolean hasReply,
               Long requestId, Status requestStatus, Long requirementId) {
    }

    // 只有与来信匹配的结构化申请才会关联。驳回后可以再次提交，旧申请仍可按编号查阅。
    String DETAILS = """
            SELECT t.id, t.project_id, t.kind, t.title, t.message, t.base_change_id, t.from_days, t.to_days,
                   t.baseline_run_id, t.delivered_run_id, t.created_at, t.delivered_at, c.session_id,
                   EXISTS (SELECT 1 FROM message m WHERE m.conversation_id = c.id AND m.role = 'ASSISTANT') AS has_reply,
                   cr.id AS request_id, cr.status AS request_status, cr.requirement_id
              FROM client_change_task t
              LEFT JOIN conversation c ON c.project_id = t.project_id AND c.id = t.conversation_id
              LEFT JOIN requirement_change_request cr ON cr.id = (
                   SELECT r.id FROM requirement_change_request r
                    WHERE r.project_id = t.project_id AND r.client_task_id = t.id ORDER BY r.id DESC LIMIT 1)
             WHERE t.project_id = #{projectId}
            """;

    @Select(DETAILS + " ORDER BY t.id DESC")
    List<Row> list(long projectId);

    @Select(DETAILS + " AND t.id = #{taskId}")
    Row find(long projectId, long taskId);

    @Select(DETAILS + " AND t.conversation_id = #{conversationId}")
    Row interview(long projectId, long conversationId);

    @Select("""
            SELECT id FROM client_change_task WHERE project_id = #{projectId} AND base_change_id = #{baseChangeId}
                AND from_days = #{fromDays} AND to_days = #{toDays} AND delivered_run_id IS NULL
            """)
    Long matching(long projectId, long baseChangeId, int fromDays, int toDays);

    @Insert("""
            INSERT INTO client_change_task
                (project_id, kind, title, message, base_change_id, from_days, to_days, baseline_run_id)
            VALUES (#{projectId}, #{kind}, #{title}, #{message}, #{baseChangeId}, #{fromDays}, #{toDays}, #{runId})
            """)
    void issue(long projectId, String kind, String title, String message, long baseChangeId,
               int fromDays, int toDays, String runId);

    @Update("""
            UPDATE client_change_task SET conversation_id = #{conversationId}
            WHERE project_id = #{projectId} AND id = #{taskId} AND conversation_id IS NULL
            """)
    int attach(long projectId, long taskId, long conversationId);

    @Update("""
            UPDATE client_change_task SET delivered_run_id = #{runId}, delivered_at = CURRENT_TIMESTAMP(3)
            WHERE project_id = #{projectId} AND id = #{taskId} AND delivered_run_id IS NULL
            """)
    int deliver(long projectId, long taskId, String runId);
}

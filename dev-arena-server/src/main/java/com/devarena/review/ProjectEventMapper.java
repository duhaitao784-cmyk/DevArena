package com.devarena.review;

import java.time.Instant;
import java.util.List;

import com.devarena.review.ProjectEvent.Type;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 仅投影历史中实际保存的事件。不要用会被覆盖的 updated_at 或接入快照推测历史。 */
@Mapper
public interface ProjectEventMapper {

    // 同一毫秒按固定的来源顺序和表内主键排序。申请和决定共用编号，各自使用当时的时间与状态。
    String PROJECT = """
            SELECT 'PROJECT_CREATED' AS event_type, 10 AS priority, id AS source_id, created_at AS occurred_at,
                   NULL AS reference, NULL AS sequence_no, NULL AS requirement_id, NULL AS version,
                   NULL AS action, NULL AS outcome, NULL AS cleanup_status, NULL AS acceptance_run_id,
                   NULL AS source_message_id
              FROM project WHERE id = #{projectId}
            """;
    String EXECUTION = """
            SELECT 'AGENT_EXECUTION' AS event_type, 20 AS priority, id AS source_id, started_at AS occurred_at,
                   execution_id, NULL, NULL, NULL, operation, status, NULL, NULL, NULL
              FROM agent_execution WHERE project_id = #{projectId}
            """;
    String TURN = """
            SELECT 'INTERVIEW_TURN' AS event_type, 30 AS priority, a.id AS source_id, a.created_at AS occurred_at,
                   c.session_id, a.sequence_no, NULL, NULL, NULL, NULL, NULL, NULL, a.id
            """ + ProjectReviewMapper.TURNS;
    String REQUEST = """
            SELECT 'CHANGE_REQUESTED' AS event_type, 40 AS priority, id AS source_id, created_at AS occurred_at,
                   NULL, NULL, requirement_id, base_version, NULL, 'PENDING', NULL, NULL, source_message_id
              FROM requirement_change_request WHERE project_id = #{projectId}
            """;
    String VERSION = """
            SELECT 'REQUIREMENT_VERSION' AS event_type, 50 AS priority, v.id AS source_id, v.created_at AS occurred_at,
                   cr.id, NULL, v.requirement_id, v.version, v.change_type,
                   CAST(v.snapshot->>'$.status' AS CHAR(16) CHARACTER SET ascii) COLLATE ascii_bin,
                   NULL, NULL, r.source_message_id
              FROM requirement_change v
              JOIN requirement r ON r.id = v.requirement_id
              LEFT JOIN requirement_change_request cr
                ON cr.project_id = r.project_id AND cr.requirement_id = r.id AND cr.applied_version = v.version
             WHERE r.project_id = #{projectId}
            """;
    String DECISION = """
            SELECT 'CHANGE_DECIDED' AS event_type, 60 AS priority, id AS source_id, decided_at AS occurred_at,
                   NULL, NULL, requirement_id, COALESCE(applied_version, base_version),
                   NULL, status, NULL, NULL, source_message_id
              FROM requirement_change_request WHERE project_id = #{projectId} AND decided_at IS NOT NULL
            """;
    String ACCEPTANCE = """
            SELECT 'ACCEPTANCE_RUN' AS event_type, 70 AS priority, id AS source_id, started_at AS occurred_at,
                   run_id, NULL, NULL, integration_version, NULL, status, cleanup_status, NULL, NULL
              FROM acceptance_run WHERE project_id = #{projectId}
            """;
    String INCIDENT = """
            SELECT 'INCIDENT_RUN' AS event_type, 80 AS priority, id AS source_id, started_at AS occurred_at,
                   run_id, NULL, NULL, integration_version, incident_id, status, cleanup_status, acceptance_run_id, NULL
              FROM incident_run WHERE project_id = #{projectId}
            """;

    String LETTER = """
            SELECT 'CLIENT_TASK' AS event_type, 100 AS priority, id AS source_id, created_at AS occurred_at,
                   baseline_run_id, NULL, NULL, NULL, title, NULL, NULL, NULL, NULL
              FROM client_change_task WHERE project_id = #{projectId}
            """;
    // 同一项目的一份平台报告最多试订一次，借用该报告的主键作为稳定事件编号。
    // 试订中到已完成沿用开始时间。V13 之前只有凭证，以实际交付时间展示，不补造检查。
    String DELIVERY = """
            SELECT 'CLIENT_DELIVERY' AS event_type, 90 AS priority, a.id AS source_id, d.started AS occurred_at,
                   d.run_id, t.id, NULL, d.attempt, t.title, d.status, NULL, NULL, NULL
              FROM (
                SELECT task_id, attempt, run_id, status,
                       CAST(REPLACE(REPLACE(receipt->>'$.startedAt', 'T', ' '), 'Z', '') AS DATETIME(3)) AS started
                  FROM client_delivery WHERE project_id = #{projectId}
                UNION ALL
                SELECT old.id, NULL, old.delivered_run_id, 'LEGACY', old.delivered_at
                  FROM client_change_task old
                 WHERE old.project_id = #{projectId} AND old.delivered_run_id IS NOT NULL
                   AND NOT EXISTS (SELECT 1 FROM client_delivery x
                                    WHERE x.project_id = old.project_id AND x.task_id = old.id)
              ) d
              JOIN client_change_task t ON t.project_id = #{projectId} AND t.id = d.task_id
              JOIN acceptance_run a ON a.project_id = t.project_id AND a.run_id = d.run_id
            """;

    record Anchor(Instant occurredAt, int priority, long sourceId) {
    }

    String UNION = " UNION ALL ";

    @Select("SELECT occurred_at, priority, source_id FROM ("
            + PROJECT + UNION + EXECUTION + UNION + TURN + UNION + REQUEST + UNION
            + VERSION + UNION + DECISION + UNION + ACCEPTANCE + UNION + INCIDENT + UNION + DELIVERY + UNION + LETTER
            + ") e WHERE event_type = #{type} AND source_id = #{sourceId}")
    Anchor anchor(long projectId, Type type, long sourceId);

    record Row(Type eventType, int priority, long sourceId, Instant occurredAt, String reference, Long sequenceNo,
               Long requirementId, Integer version, String action, String outcome, String cleanupStatus,
               String acceptanceRunId, Long sourceMessageId, String reportId) {
    }

    // 每个来源最多贡献一页候选。游标和类型必须先于各自的 LIMIT 生效，否则容易漏掉后续页。
    String BOUND = """
            <trim prefix="HAVING" prefixOverrides="AND ">
              <if test="type != null">AND event_type = #{type}</if>
              <if test="after != null">
                AND (occurred_at, priority, source_id) > (#{after.occurredAt}, #{after.priority}, #{after.sourceId})
              </if>
            </trim>
            ORDER BY occurred_at, source_id LIMIT #{limit})
            """;

    String NEXT = BOUND + UNION + "(";

    // 先选出这一页，再核对是否确有报告。升级前的成功评审、跳过或失败的执行都不生成空链接。
    @Select("<script>SELECT e.*, r.report_id FROM ((" + PROJECT + NEXT + EXECUTION + NEXT + TURN + NEXT + REQUEST + NEXT
            + VERSION + NEXT + DECISION + NEXT + ACCEPTANCE + NEXT + INCIDENT + NEXT + DELIVERY + NEXT + LETTER + BOUND
            + """
             ORDER BY occurred_at, priority, source_id LIMIT #{limit}) e
             LEFT JOIN project_review_report r ON e.event_type = 'AGENT_EXECUTION' AND e.action = 'REVIEW_PROJECT'
                 AND r.project_id = #{projectId} AND r.report_id = e.reference
             ORDER BY e.occurred_at, e.priority, e.source_id
             </script>
            """)
    List<Row> page(long projectId, Type type, Anchor after, int limit);
}

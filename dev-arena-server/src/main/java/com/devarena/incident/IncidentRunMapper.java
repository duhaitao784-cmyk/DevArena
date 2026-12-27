package com.devarena.incident;

import java.time.Instant;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.incident.IncidentReport.Status;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IncidentRunMapper {

    @Insert("""
            INSERT INTO incident_run (project_id, run_id, incident_id, catalog_revision, acceptance_run_id,
                integration_version, started_at, duration_ms, status, code, triggered, cleanup_status, report)
            VALUES (#{run.projectId}, #{run.runId}, #{run.incidentId}, #{run.catalogRevision},
                #{run.baseline.acceptanceRunId}, #{run.baseline.integrationVersion}, #{run.startedAt},
                #{run.durationMs}, #{run.status}, #{run.code}, #{run.triggered}, #{run.cleanup.status}, #{report})
            """)
    void insert(IncidentReport run, String report);

    record Summary(long projectId, String runId, String incidentId, int catalogRevision, String acceptanceRunId,
                   int integrationVersion, Instant startedAt, long durationMs, Status status, String code,
                   boolean triggered, CleanupStatus cleanupStatus) {
    }

    @Select("""
            <script>
            SELECT project_id, run_id, incident_id, catalog_revision, acceptance_run_id, integration_version,
                   started_at, duration_ms, status, code, triggered, cleanup_status
              FROM incident_run WHERE project_id = #{projectId}
            <if test="incidentId != null">AND incident_id = #{incidentId}</if>
            <if test="status != null">AND status = #{status}</if>
            <if test="cleanupStatus != null">AND cleanup_status = #{cleanupStatus}</if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Summary> list(long projectId, String incidentId, Status status, CleanupStatus cleanupStatus, int offset, int limit);

    @Select("SELECT report FROM incident_run WHERE project_id = #{projectId} AND run_id = #{runId}")
    String report(long projectId, String runId);

    record ReviewRow(String incidentId, String runId, String report, int runCount, String previousRunId,
                     Status previousStatus, String previousCode, int reviewCount, String lastReviewRunId) {
    }

    /** 先按基线和保存顺序限定范围，再逐题取最后一份完整报告。旧清理警告不随复测通过而消失。 */
    @Select("""
            <script>
            WITH ranked AS (
                SELECT id, ROW_NUMBER() OVER recent AS position_in_topic,
                       LEAD(id) OVER recent AS previous_id, COUNT(*) OVER topic AS run_count,
                       COUNT(CASE WHEN cleanup_status = 'REVIEW_REQUIRED' THEN 1 END) OVER topic AS review_count,
                       MAX(CASE WHEN cleanup_status = 'REVIEW_REQUIRED' THEN id END) OVER topic AS last_review_id
                  FROM incident_run
                 WHERE project_id = #{projectId} AND acceptance_run_id = #{acceptanceRunId}
                   AND catalog_revision = #{catalogRevision}
                <if test="asOfRunId != null">
                   AND id &lt;= (SELECT id FROM incident_run WHERE project_id = #{projectId} AND run_id = #{asOfRunId})
                </if>
                WINDOW topic AS (PARTITION BY incident_id), recent AS (topic ORDER BY id DESC)
            )
            SELECT r.incident_id, r.run_id, r.report, s.run_count, p.run_id AS previous_run_id,
                   p.status AS previous_status, p.code AS previous_code, s.review_count, c.run_id AS last_review_run_id
              FROM ranked s JOIN incident_run r ON r.id = s.id
              LEFT JOIN incident_run p ON p.id = s.previous_id
              LEFT JOIN incident_run c ON c.id = s.last_review_id
             WHERE s.position_in_topic = 1
             ORDER BY r.id
            </script>
            """)
    List<ReviewRow> review(long projectId, String acceptanceRunId, int catalogRevision, String asOfRunId);
}

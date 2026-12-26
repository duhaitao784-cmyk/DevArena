package com.devarena.acceptance;

import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Status;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AcceptanceRunMapper {

    String SUMMARY = """
            SELECT run_id, project_id, integration_version, application_version, scenario_id,
                   scenario_revision, suite_version, started_at, duration_ms, status, total,
                   passed, failed, blocked, skipped, cleanup_status
              FROM acceptance_run
             WHERE project_id = #{projectId}
            """;

    @Insert("""
            INSERT INTO acceptance_run (run_id, project_id, integration_version, application_version, scenario_id,
                scenario_revision, suite_version, started_at, duration_ms, status, total,
                passed, failed, blocked, skipped, cleanup_status, evidence)
            VALUES (#{report.runId}, #{report.projectId}, #{report.integrationVersion}, #{report.applicationVersion},
                #{report.scenarioId}, #{report.scenarioRevision}, #{report.suiteVersion}, #{report.startedAt},
                #{report.durationMs}, #{report.status}, #{report.total}, #{report.passed}, #{report.failed},
                #{report.blocked}, #{report.skipped}, #{report.cleanup.status}, #{evidence})
            """)
    void insert(AcceptanceReport report, String evidence);

    @Select("<script>" + SUMMARY + """
            <if test="status != null">AND status = #{status}</if>
            <if test="cleanupStatus != null">AND cleanup_status = #{cleanupStatus}</if>
            <if test="applicationVersion != null">AND application_version = #{applicationVersion}</if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<AcceptanceSummary> list(long projectId, Status status, CleanupStatus cleanupStatus,
                                 String applicationVersion, int offset, int limit);

    @Select(SUMMARY + " AND run_id = #{runId}")
    AcceptanceSummary find(long projectId, String runId);

    record Payload(long id, String evidence) {
    }

    @Select("SELECT id, evidence FROM acceptance_run WHERE project_id = #{projectId} AND run_id = #{runId}")
    Payload payload(long projectId, String runId);
}

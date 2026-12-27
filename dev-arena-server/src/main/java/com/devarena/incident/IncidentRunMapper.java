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
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Summary> list(long projectId, String incidentId, Status status, int offset, int limit);

    @Select("SELECT report FROM incident_run WHERE project_id = #{projectId} AND run_id = #{runId}")
    String report(long projectId, String runId);
}

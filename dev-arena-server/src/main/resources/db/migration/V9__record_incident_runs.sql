-- 每轮演练关联同一项目下的正常验收报告。单独留存，不改变验收历史的先后次序。
ALTER TABLE acceptance_run ADD UNIQUE KEY uk_acceptance_project_run (project_id, run_id);

CREATE TABLE incident_run (
    id                  BIGINT NOT NULL AUTO_INCREMENT,
    project_id          BIGINT NOT NULL,
    run_id              CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    incident_id         VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    catalog_revision    INT NOT NULL,
    acceptance_run_id   CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    integration_version INT NOT NULL,
    started_at          DATETIME(3) NOT NULL COMMENT '演练开始时间，UTC',
    duration_ms         BIGINT NOT NULL,
    status              VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code                VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    triggered           BOOLEAN NOT NULL,
    cleanup_status      VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    report              JSON NOT NULL COMMENT '当时的题目、基线版本、逐次回执、回查和清理结果',
    PRIMARY KEY (id),
    UNIQUE KEY uk_incident_run (run_id),
    KEY idx_incident_project (project_id, id),
    KEY idx_incident_topic (project_id, incident_id, id),
    CONSTRAINT fk_incident_baseline FOREIGN KEY (project_id, acceptance_run_id)
        REFERENCES acceptance_run (project_id, run_id),
    CONSTRAINT chk_incident_summary CHECK (
        catalog_revision > 0 AND integration_version > 0 AND duration_ms >= 0
        AND status IN ('PASSED', 'FAILED', 'BLOCKED') AND triggered IN (0, 1)
        AND cleanup_status IN ('NOT_NEEDED', 'VERIFIED', 'REVIEW_REQUIRED')
        AND (status = 'BLOCKED' OR triggered = 1)
        AND (status <> 'PASSED' OR cleanup_status = 'VERIFIED')
    ),
    CONSTRAINT chk_incident_report CHECK (
        JSON_TYPE(report) = 'OBJECT'
        AND JSON_CONTAINS_PATH(report, 'all', '$.runId', '$.projectId', '$.incidentId', '$.catalogRevision',
            '$.baseline.acceptanceRunId', '$.baseline.integrationVersion', '$.status', '$.code',
            '$.startedAt', '$.durationMs', '$.triggered', '$.plannedAttempts', '$.attempts', '$.slot',
            '$.cleanup.status', '$.cleanup.pending')
        AND report->>'$.runId' = run_id AND report->>'$.projectId' = project_id
        AND report->>'$.incidentId' = incident_id AND report->>'$.catalogRevision' = catalog_revision
        AND report->>'$.baseline.acceptanceRunId' = acceptance_run_id
        AND report->>'$.baseline.integrationVersion' = integration_version
        AND report->>'$.status' = status AND report->>'$.code' = code
        AND report->>'$.durationMs' = duration_ms
        AND report->>'$.triggered' = IF(triggered, 'true', 'false')
        AND JSON_TYPE(report->'$.attempts') = 'ARRAY'
        AND (status <> 'PASSED' OR JSON_LENGTH(report, '$.attempts') = report->>'$.plannedAttempts')
        AND report->>'$.cleanup.status' = cleanup_status AND JSON_TYPE(report->'$.cleanup.pending') = 'ARRAY'
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='按训练项目保留的故障演练报告';

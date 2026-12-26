-- 每次验收和清理结束后追加一行。只关联训练项目，不依赖随后可变化或解除的应用绑定。
CREATE TABLE acceptance_run (
    id                  BIGINT NOT NULL AUTO_INCREMENT,
    project_id          BIGINT NOT NULL,
    run_id              CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    integration_version INT NOT NULL,
    application_version VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scenario_id         VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scenario_revision   INT NOT NULL,
    suite_version       VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    started_at          DATETIME(3) NOT NULL COMMENT '验收开始时间，UTC',
    duration_ms         BIGINT NOT NULL,
    status              VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    total               INT NOT NULL,
    passed              INT NOT NULL,
    failed              INT NOT NULL,
    blocked             INT NOT NULL,
    skipped             INT NOT NULL,
    cleanup_status      VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    evidence            JSON NOT NULL COMMENT '当时的选座、时段、逐项结果及清理回执',
    PRIMARY KEY (id),
    UNIQUE KEY uk_acceptance_run (run_id),
    KEY idx_acceptance_project (project_id, id),
    KEY idx_acceptance_status (project_id, status, id),
    KEY idx_acceptance_cleanup (project_id, cleanup_status, id),
    CONSTRAINT fk_acceptance_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT chk_acceptance_versions CHECK (integration_version > 0 AND scenario_revision > 0
        AND CHAR_LENGTH(application_version) > 0 AND CHAR_LENGTH(scenario_id) > 0 AND CHAR_LENGTH(suite_version) > 0),
    CONSTRAINT chk_acceptance_counts CHECK (duration_ms >= 0 AND total > 0
        AND passed >= 0 AND failed >= 0 AND blocked >= 0 AND skipped >= 0
        AND total = passed + failed + blocked + skipped),
    CONSTRAINT chk_acceptance_result CHECK (
        (status = 'PASSED' AND passed = total AND cleanup_status = 'VERIFIED')
        OR (status = 'FAILED' AND failed > 0)
        OR (status = 'BLOCKED' AND failed = 0 AND (blocked > 0 OR skipped > 0 OR cleanup_status = 'REVIEW_REQUIRED'))
    ),
    CONSTRAINT chk_acceptance_evidence CHECK (
        JSON_TYPE(evidence) = 'OBJECT'
        AND JSON_CONTAINS_PATH(evidence, 'all', '$.slot', '$.checks', '$.cleanup.status', '$.cleanup.pending')
        AND JSON_TYPE(evidence->'$.slot') = 'OBJECT'
        AND JSON_TYPE(evidence->'$.checks') = 'ARRAY' AND JSON_LENGTH(evidence, '$.checks') = total
        AND JSON_TYPE(evidence->'$.cleanup.pending') = 'ARRAY'
        AND cleanup_status IN ('NOT_NEEDED', 'VERIFIED', 'REVIEW_REQUIRED')
        AND evidence->>'$.cleanup.status' = cleanup_status
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='按训练项目保留的验收历史';

-- 错题由交付回执推导。只保存学员主动执行的专项练习，保留当时的来源、规则和清理证据。
CREATE TABLE regression_run (
    project_id     BIGINT NOT NULL,
    task_id        BIGINT NOT NULL,
    check_id       VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    attempt        INT NOT NULL,
    failed_attempt INT NOT NULL,
    run_id         CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status         VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt        JSON NOT NULL,
    PRIMARY KEY (project_id, task_id, check_id, attempt),
    UNIQUE KEY uk_regression_run (run_id),
    KEY idx_regression_status (status),
    CONSTRAINT fk_regression_failure FOREIGN KEY (project_id, task_id, failed_attempt)
        REFERENCES client_delivery (project_id, task_id, attempt),
    CONSTRAINT chk_regression_run CHECK (attempt > 0 AND status IN ('RUNNING', 'PASSED', 'FAILED', 'BLOCKED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目错题专项练习与清理回执';

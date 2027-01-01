-- 每份平台报告最多启动一次专项验收。旧版已交付来信保留原凭证，不补造检查和评语。
CREATE TABLE client_delivery (
    project_id     BIGINT NOT NULL,
    task_id        BIGINT NOT NULL,
    attempt        INT NOT NULL,
    run_id         CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status         VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt        JSON NOT NULL,
    PRIMARY KEY (project_id, task_id, attempt),
    UNIQUE KEY uk_delivery_run (project_id, run_id),
    KEY idx_delivery_status (status),
    CONSTRAINT fk_delivery_task FOREIGN KEY (project_id, task_id)
        REFERENCES client_change_task (project_id, id),
    CONSTRAINT fk_delivery_run FOREIGN KEY (project_id, run_id)
        REFERENCES acceptance_run (project_id, run_id),
    CONSTRAINT chk_delivery_receipt CHECK (attempt > 0 AND status IN ('REVIEWING', 'REWORK', 'BLOCKED', 'PASSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='王经理交付验收与逐次返工回执';

-- 批次只保存确认时的题单和前次依据。已执行的题目沿用专项回执，未执行的题目不占练习次数。
CREATE TABLE regression_batch (
    project_id   BIGINT NOT NULL,
    attempt      INT NOT NULL,
    batch_id     CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status       VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    plan         JSON NOT NULL,
    completed_at DATETIME(3) NULL,
    reason       VARCHAR(255) NULL,
    PRIMARY KEY (project_id, attempt),
    UNIQUE KEY uk_regression_batch (project_id, batch_id),
    KEY idx_regression_batch_status (status, project_id),
    CONSTRAINT fk_batch_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT chk_regression_batch CHECK (attempt > 0 AND (
        (status = 'RUNNING' AND completed_at IS NULL AND reason IS NULL) OR
        (status = 'COMPLETED' AND completed_at IS NOT NULL AND reason IS NULL) OR
        (status = 'PAUSED' AND completed_at IS NOT NULL AND reason IS NOT NULL)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='交付前回归清单与批次进度';

ALTER TABLE regression_run
    ADD COLUMN batch_attempt INT NULL COMMENT '批次序号，单题练习为空',
    ADD UNIQUE KEY uk_regression_batch_item (project_id, batch_attempt, task_id, check_id),
    ADD CONSTRAINT fk_regression_batch FOREIGN KEY (project_id, batch_attempt)
        REFERENCES regression_batch (project_id, attempt);

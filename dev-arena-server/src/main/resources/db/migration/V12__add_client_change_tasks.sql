-- 客户来信独立于问答，不伪造学员发言。只保存新验收触发的事件，不回填历史。
CREATE TABLE client_change_task (
    id                  BIGINT NOT NULL AUTO_INCREMENT,
    project_id          BIGINT NOT NULL,
    kind                VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title               VARCHAR(100) NOT NULL,
    message             VARCHAR(1000) NOT NULL,
    base_change_id      BIGINT NOT NULL,
    from_days           INT NOT NULL,
    to_days             INT NOT NULL,
    baseline_run_id     CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    conversation_id     BIGINT NULL,
    delivered_run_id    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    created_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    delivered_at        DATETIME(3) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_task_project_id (project_id, id),
    UNIQUE KEY uk_task_kind (project_id, kind),
    UNIQUE KEY uk_task_rule (project_id, base_change_id),
    UNIQUE KEY uk_task_conversation (project_id, conversation_id),
    CONSTRAINT fk_task_baseline FOREIGN KEY (project_id, baseline_run_id)
        REFERENCES acceptance_run (project_id, run_id),
    CONSTRAINT fk_task_delivery FOREIGN KEY (project_id, delivered_run_id)
        REFERENCES acceptance_run (project_id, run_id),
    CONSTRAINT fk_task_conversation FOREIGN KEY (project_id, conversation_id)
        REFERENCES conversation (project_id, id),
    CONSTRAINT chk_task_days CHECK (base_change_id >= 0 AND from_days BETWEEN 1 AND 30
        AND to_days BETWEEN 1 AND 30 AND from_days <> to_days),
    CONSTRAINT chk_task_delivery CHECK ((delivered_run_id IS NULL AND delivered_at IS NULL)
        OR (delivered_run_id IS NOT NULL AND delivered_at IS NOT NULL AND delivered_run_id <> baseline_run_id))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='每个项目按交付进度触发的甲方来信';

ALTER TABLE requirement_change_request
    ADD COLUMN client_task_id BIGINT NULL COMMENT '与本次送审规则相符的甲方来信',
    ADD KEY idx_change_task (project_id, client_task_id, id),
    ADD CONSTRAINT fk_change_task FOREIGN KEY (project_id, client_task_id)
        REFERENCES client_change_task (project_id, id);

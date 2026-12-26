-- 一次请求结束后写入一行，联合采访的角色与调用按发生顺序保存。仅记录指标，不复制消息内容。
CREATE TABLE agent_execution (
    id              BIGINT NOT NULL AUTO_INCREMENT,
    execution_id    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    project_id      BIGINT NOT NULL,
    conversation_id BIGINT NULL,
    operation       VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status          VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    error_code      VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    started_at      DATETIME(3) NOT NULL,
    duration_ms     BIGINT NOT NULL,
    model_calls     INT NOT NULL,
    tool_calls      INT NOT NULL,
    reported_calls  INT NOT NULL COMMENT '模型返回有效用量的调用次数',
    input_tokens    BIGINT NULL,
    output_tokens   BIGINT NULL,
    total_tokens    BIGINT NULL,
    steps           JSON NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_execution_id (execution_id),
    KEY idx_execution_project (project_id, id),
    KEY idx_execution_session (project_id, conversation_id, id),
    CONSTRAINT fk_execution_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_execution_session FOREIGN KEY (project_id, conversation_id) REFERENCES conversation (project_id, id),
    CONSTRAINT chk_execution_status CHECK (status IN ('SUCCEEDED', 'FAILED', 'PARTIAL', 'SKIPPED', 'CANCELLED')),
    CONSTRAINT chk_execution_metrics CHECK (duration_ms >= 0 AND model_calls >= 0 AND tool_calls >= 0
        AND reported_calls BETWEEN 0 AND model_calls),
    CONSTRAINT chk_execution_usage CHECK (
        (reported_calls = 0 AND input_tokens IS NULL AND output_tokens IS NULL AND total_tokens IS NULL) OR
        (reported_calls > 0 AND input_tokens IS NOT NULL AND output_tokens IS NOT NULL AND total_tokens IS NOT NULL
            AND input_tokens >= 0 AND output_tokens >= 0 AND total_tokens >= 0)),
    CONSTRAINT chk_execution_steps CHECK (JSON_TYPE(steps) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Agent 执行摘要和调用步骤';

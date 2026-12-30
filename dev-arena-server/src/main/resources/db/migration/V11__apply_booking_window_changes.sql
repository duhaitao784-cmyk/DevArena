-- 只认明确送审的参数。旧的文字申请没有规则含义，原有报告也不回填为当前值。
ALTER TABLE requirement_change_request
    ADD COLUMN window_base_change_id BIGINT NULL COMMENT '送审时的生效申请，0 表示场景原值',
    ADD COLUMN window_from_days INT NULL,
    ADD COLUMN window_to_days INT NULL,
    ADD COLUMN pending_window TINYINT GENERATED ALWAYS AS
        (CASE WHEN status = 'PENDING' AND window_to_days IS NOT NULL THEN 1 END) VIRTUAL,
    ADD UNIQUE KEY uk_pending_window (project_id, pending_window),
    ADD CONSTRAINT chk_window_change CHECK (
        (window_base_change_id IS NULL AND window_from_days IS NULL AND window_to_days IS NULL)
        OR (window_base_change_id IS NOT NULL AND window_base_change_id >= 0
            AND window_from_days IS NOT NULL AND window_from_days > 0
            AND window_to_days IS NOT NULL AND window_to_days BETWEEN 1 AND 30
            AND window_from_days <> window_to_days AND proposed_kind IS NOT NULL AND proposed_kind = 'CONSTRAINT'));

ALTER TABLE acceptance_run
    ADD COLUMN max_days_ahead INT NULL COMMENT '本轮实际使用的预约上限',
    ADD COLUMN rule_change_id BIGINT NULL COMMENT '规则来源申请，0 表示场景原值',
    ADD CONSTRAINT chk_run_window CHECK (
        (max_days_ahead IS NULL AND rule_change_id IS NULL)
        OR (max_days_ahead IS NOT NULL AND max_days_ahead > 0
            AND rule_change_id IS NOT NULL AND rule_change_id >= 0));

-- 已确认的需求在协商期间继续生效。申请单只引用原版本，批准后才关联新版本。
ALTER TABLE requirement ADD UNIQUE KEY uk_requirement_project_id (project_id, id);

CREATE TABLE requirement_change_request (
    id                   BIGINT NOT NULL AUTO_INCREMENT,
    project_id           BIGINT NOT NULL,
    requirement_id       BIGINT NOT NULL,
    base_version         INT NOT NULL,
    proposed_title       VARCHAR(200) NOT NULL,
    proposed_description TEXT NOT NULL,
    proposed_kind        VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    reason               VARCHAR(500) NOT NULL COMMENT '提出变更的原因',
    impact               VARCHAR(1000) NOT NULL COMMENT '对范围、工期、成本或验收的影响',
    source_message_id    BIGINT NULL COMMENT '本次变更引用的甲方消息，不覆盖最初的需求出处',
    source_quote         VARCHAR(600) NULL,
    status               VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    decision_reason      VARCHAR(500) NULL,
    applied_version      INT NULL,
    created_at           DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    decided_at           DATETIME(3) NULL,
    -- MySQL 唯一索引允许多个 NULL。已结束的申请不占用待处理名额。
    pending_slot         TINYINT GENERATED ALWAYS AS (CASE WHEN status = 'PENDING' THEN 1 END) VIRTUAL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_change_request_pending (requirement_id, pending_slot),
    UNIQUE KEY uk_change_request_applied (requirement_id, applied_version),
    KEY idx_change_request_project (project_id, id),
    KEY idx_change_request_queue (project_id, status, id),
    KEY idx_change_request_requirement (project_id, requirement_id, id),
    CONSTRAINT fk_change_request_requirement FOREIGN KEY (project_id, requirement_id)
        REFERENCES requirement (project_id, id),
    CONSTRAINT fk_change_request_base FOREIGN KEY (requirement_id, base_version)
        REFERENCES requirement_change (requirement_id, version),
    CONSTRAINT fk_change_request_applied FOREIGN KEY (requirement_id, applied_version)
        REFERENCES requirement_change (requirement_id, version),
    CONSTRAINT fk_change_request_source FOREIGN KEY (project_id, source_message_id)
        REFERENCES message (project_id, id),
    CONSTRAINT chk_change_request_text CHECK (CHAR_LENGTH(TRIM(proposed_title)) > 0
        AND CHAR_LENGTH(TRIM(proposed_description)) > 0 AND CHAR_LENGTH(TRIM(reason)) > 0
        AND CHAR_LENGTH(TRIM(impact)) > 0),
    CONSTRAINT chk_change_request_kind CHECK (proposed_kind IS NULL OR
        proposed_kind IN ('FEATURE', 'CONSTRAINT', 'PREFERENCE', 'FACT')),
    CONSTRAINT chk_change_request_source CHECK (
        (source_message_id IS NULL AND source_quote IS NULL) OR
        (source_message_id IS NOT NULL AND source_quote IS NOT NULL AND CHAR_LENGTH(TRIM(source_quote)) > 0)),
    CONSTRAINT chk_change_request_decision CHECK (
        (status = 'PENDING' AND decided_at IS NULL AND decision_reason IS NULL AND applied_version IS NULL) OR
        (status = 'APPROVED' AND decided_at IS NOT NULL AND applied_version IS NOT NULL
            AND applied_version = base_version + 1) OR
        (status = 'REJECTED' AND decided_at IS NOT NULL AND applied_version IS NULL
            AND decision_reason IS NOT NULL AND CHAR_LENGTH(TRIM(decision_reason)) > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='已确认需求的变更申请与处理结果';

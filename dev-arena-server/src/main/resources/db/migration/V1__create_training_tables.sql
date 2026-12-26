-- 平台只保存练习引用的场景 ID 和内容版本。场景定义继续由 YAML 管理。
CREATE TABLE project (
    id                BIGINT NOT NULL AUTO_INCREMENT,
    name              VARCHAR(128) NOT NULL COMMENT '学员为本次练习起的名称',
    scenario_id       VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    scenario_revision INT NOT NULL COMMENT '创建项目时使用的场景内容版本',
    status            VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
    created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_project_status_updated (status, updated_at, id),
    CONSTRAINT chk_project_name CHECK (CHAR_LENGTH(TRIM(name)) > 0),
    CONSTRAINT chk_project_scenario CHECK (CHAR_LENGTH(TRIM(scenario_id)) > 0 AND scenario_revision > 0),
    CONSTRAINT chk_project_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='训练项目';

CREATE TABLE conversation (
    id          BIGINT NOT NULL AUTO_INCREMENT,
    project_id  BIGINT NOT NULL,
    session_id  VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '对话 API 的 sessionId，区分大小写',
    title       VARCHAR(160) NULL,
    created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_conversation_session (session_id),
    UNIQUE KEY uk_conversation_project_id (project_id, id),
    KEY idx_conversation_project_updated (project_id, updated_at, id),
    CONSTRAINT fk_conversation_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT chk_conversation_session CHECK (CHAR_LENGTH(TRIM(session_id)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目会话';

-- 复合外键保证消息所属的会话、引用消息的需求属于同一项目。
CREATE TABLE message (
    id              BIGINT NOT NULL AUTO_INCREMENT,
    project_id      BIGINT NOT NULL,
    conversation_id BIGINT NOT NULL,
    sequence_no     BIGINT NOT NULL COMMENT '会话内的消息顺序，从 1 开始',
    role            VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    content         MEDIUMTEXT NOT NULL COMMENT '完整消息正文，流式分片合并后保存',
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_message_sequence (conversation_id, sequence_no),
    UNIQUE KEY uk_message_project_id (project_id, id),
    KEY idx_message_project_conversation (project_id, conversation_id),
    CONSTRAINT fk_message_conversation FOREIGN KEY (project_id, conversation_id)
        REFERENCES conversation (project_id, id),
    CONSTRAINT chk_message_sequence CHECK (sequence_no > 0),
    CONSTRAINT chk_message_role CHECK (role IN ('USER', 'ASSISTANT')),
    CONSTRAINT chk_message_content CHECK (CHAR_LENGTH(TRIM(content)) > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学员与甲方的对话消息';

CREATE TABLE requirement (
    id                BIGINT NOT NULL AUTO_INCREMENT,
    project_id        BIGINT NOT NULL,
    source_message_id BIGINT NULL COMMENT '首次提取需求的依据，手工录入时可为空',
    title             VARCHAR(200) NOT NULL,
    description       TEXT NOT NULL,
    status            VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'DRAFT',
    version           INT NOT NULL DEFAULT 1,
    created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    KEY idx_requirement_project_status (project_id, status, id),
    KEY idx_requirement_source (project_id, source_message_id),
    CONSTRAINT fk_requirement_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT fk_requirement_source FOREIGN KEY (project_id, source_message_id)
        REFERENCES message (project_id, id),
    CONSTRAINT chk_requirement_title CHECK (CHAR_LENGTH(TRIM(title)) > 0),
    CONSTRAINT chk_requirement_status CHECK (status IN ('DRAFT', 'CONFIRMED', 'REJECTED')),
    CONSTRAINT chk_requirement_version CHECK (version > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目需求的当前版本';

CREATE TABLE requirement_change (
    id             BIGINT NOT NULL AUTO_INCREMENT,
    requirement_id BIGINT NOT NULL,
    version        INT NOT NULL COMMENT '变更后的需求版本',
    change_type    VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    snapshot       JSON NOT NULL COMMENT '变更后的需求快照',
    reason         VARCHAR(500) NULL,
    created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_requirement_change_version (requirement_id, version),
    CONSTRAINT fk_requirement_change_requirement FOREIGN KEY (requirement_id) REFERENCES requirement (id),
    CONSTRAINT chk_requirement_change_version CHECK (version > 0),
    CONSTRAINT chk_requirement_change_type CHECK (change_type IN ('CREATED', 'UPDATED', 'CONFIRMED', 'REJECTED', 'REOPENED')),
    CONSTRAINT chk_requirement_change_snapshot CHECK (JSON_TYPE(snapshot) = 'OBJECT')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='需求变更历史';

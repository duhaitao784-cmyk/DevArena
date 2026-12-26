-- 每次只处理同一会话中尚未分析的完整问答。即使一次没有提取到草稿，也记录进度。
ALTER TABLE conversation
    ADD COLUMN extracted_through BIGINT NOT NULL DEFAULT 0 COMMENT '已完成需求提取的最后一个消息序号',
    ADD CONSTRAINT chk_conversation_extracted CHECK (extracted_through >= 0 AND MOD(extracted_through, 2) = 0);

-- 保留已有记录和手工录入的需求。自动提取时用同一项目内逐字相同的甲方原话去重。
ALTER TABLE requirement
    ADD COLUMN kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '需求类型',
    ADD COLUMN source_quote VARCHAR(600) COLLATE utf8mb4_0900_bin NULL COMMENT '来源消息中的连续原文',
    ADD CONSTRAINT chk_requirement_kind CHECK (kind IN ('FEATURE', 'CONSTRAINT', 'PREFERENCE', 'FACT')),
    ADD CONSTRAINT chk_requirement_quote CHECK (source_quote IS NULL OR
        (source_message_id IS NOT NULL AND kind IS NOT NULL AND CHAR_LENGTH(TRIM(source_quote)) > 0)),
    ADD UNIQUE KEY uk_requirement_project_quote (project_id, source_quote);

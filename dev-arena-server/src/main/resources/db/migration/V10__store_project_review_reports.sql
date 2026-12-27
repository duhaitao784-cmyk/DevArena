-- 只追加成功生成的项目评审。沿用执行编号，执行指标仍由独立的观测流程尽力写入。
CREATE TABLE project_review_report (
    id              BIGINT NOT NULL AUTO_INCREMENT,
    project_id      BIGINT NOT NULL,
    report_id       CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '本次评审的执行编号',
    created_at      DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '报告保存时间，UTC',
    format_version  SMALLINT NOT NULL COMMENT '快照格式版本，与评分规则版本独立',
    feedback        MEDIUMTEXT NOT NULL COMMENT '保留评分小数精度和评语原文的 JSON 快照',
    checksum        BINARY(32) NOT NULL COMMENT '报告编号和快照的 SHA-256，用于发现内容损坏',

    -- 摘要随正文一次生成。历史列表只读这些列，无需取回或解析整份报告。
    mode            VARCHAR(8) CHARACTER SET ascii COLLATE ascii_bin
                    AS (JSON_VALUE(feedback, '$.mode')) STORED NOT NULL,
    provider        VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin
                    AS (JSON_VALUE(feedback, '$.provider')) STORED NOT NULL,
    rules_version   VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin
                    AS (JSON_VALUE(feedback, '$.assessment.rulesVersion')) STORED NOT NULL,
    score_status    VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin
                    AS (JSON_VALUE(feedback, '$.assessment.status')) STORED NOT NULL,
    score           DECIMAL(5,2) AS (JSON_VALUE(feedback, '$.assessment.score' RETURNING DECIMAL(5,2))) STORED,
    minimum         DECIMAL(5,2) AS (JSON_VALUE(feedback, '$.assessment.range.minimum' RETURNING DECIMAL(5,2))) STORED,
    maximum         DECIMAL(5,2) AS (JSON_VALUE(feedback, '$.assessment.range.maximum' RETURNING DECIMAL(5,2))) STORED,

    PRIMARY KEY (id),
    UNIQUE KEY uk_review_report_id (report_id),
    KEY idx_review_report_project (project_id, id),
    CONSTRAINT fk_review_report_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT chk_review_report_feedback CHECK (
        JSON_VALID(feedback) AND format_version > 0
        AND JSON_VALUE(feedback, '$.assessment.projectId' RETURNING UNSIGNED) <=> project_id
        AND JSON_VALUE(feedback, '$.status') <=> 'GENERATED'
        AND JSON_VALUE(feedback, '$.agentId') <=> 'project-reviewer'
        AND ((mode = 'DEMO' AND provider = 'demo') OR (mode = 'LIVE' AND provider IN ('deepseek', 'openai')))
    ),
    CONSTRAINT chk_review_report_score CHECK (
        (score_status = 'PARTIAL' AND score IS NULL AND minimum IS NOT NULL AND maximum IS NOT NULL
            AND minimum BETWEEN 0 AND maximum AND maximum <= 100)
        OR (score_status = 'SCORED' AND score IS NOT NULL AND score BETWEEN 0 AND 100
            AND minimum IS NULL AND maximum IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目评审报告与当时的完整评分';

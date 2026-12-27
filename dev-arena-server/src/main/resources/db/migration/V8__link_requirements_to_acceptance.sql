-- 每个确认版本独立维护一组用例。清空时保留空数组和递增的关联版本，防止旧请求覆盖新设置。
CREATE TABLE requirement_acceptance (
    project_id          BIGINT NOT NULL,
    requirement_id      BIGINT NOT NULL,
    requirement_version INT NOT NULL,
    suite_version       VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    mapping_version     INT NOT NULL,
    case_ids            JSON NOT NULL COMMENT '按套件执行顺序排列的用例编号',
    updated_at          DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (project_id, requirement_id, requirement_version, suite_version),
    CONSTRAINT fk_mapping_requirement FOREIGN KEY (project_id, requirement_id)
        REFERENCES requirement (project_id, id),
    CONSTRAINT fk_mapping_snapshot FOREIGN KEY (requirement_id, requirement_version)
        REFERENCES requirement_change (requirement_id, version),
    CONSTRAINT chk_mapping_version CHECK (mapping_version > 0 AND CHAR_LENGTH(suite_version) > 0),
    CONSTRAINT chk_mapping_cases CHECK (JSON_TYPE(case_ids) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='已确认需求版本与验收用例的关联';

-- NULL 专指旧报告没有采集快照。新报告的空数组表示开跑时没有已确认需求。
ALTER TABLE acceptance_run
    ADD COLUMN requirement_snapshot JSON NULL COMMENT '本轮开始时的已确认需求及其用例关联',
    ADD CONSTRAINT chk_run_requirements CHECK (
        requirement_snapshot IS NULL OR JSON_TYPE(requirement_snapshot) = 'ARRAY'
    );

-- 每个训练项目只保留当前接入。解除绑定也保留递增版本，避免旧检查覆盖重新绑定的应用。
CREATE TABLE project_integration (
    project_id  BIGINT NOT NULL,
    version     INT NOT NULL,
    port        SMALLINT UNSIGNED NULL COMMENT '仅允许本机 HTTP，主机与清单路径不由请求指定',
    status      VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    error_code  VARCHAR(48) CHARACTER SET ascii COLLATE ascii_bin NULL,
    manifest    JSON NULL COMMENT '仅保留最近一次成功检查且校验通过的字段',
    checked_at  DATETIME(3) NULL COMMENT '最近一次检查完成时间，UTC',
    duration_ms INT UNSIGNED NULL,
    PRIMARY KEY (project_id),
    CONSTRAINT fk_integration_project FOREIGN KEY (project_id) REFERENCES project (id),
    CONSTRAINT chk_integration_version CHECK (version > 0),
    CONSTRAINT chk_integration_port CHECK (
        (status = 'UNBOUND' AND port IS NULL)
        OR (status IN ('UNCHECKED', 'CONNECTED', 'FAILED') AND port IS NOT NULL AND port >= 1024)
    ),
    CONSTRAINT chk_integration_check CHECK (
        (status IN ('UNBOUND', 'UNCHECKED') AND checked_at IS NULL AND duration_ms IS NULL)
        OR (status IN ('CONNECTED', 'FAILED') AND checked_at IS NOT NULL AND duration_ms IS NOT NULL)
    ),
    CONSTRAINT chk_integration_result CHECK (
        (status = 'CONNECTED' AND manifest IS NOT NULL AND JSON_TYPE(manifest) = 'OBJECT' AND error_code IS NULL)
        OR (status = 'FAILED' AND manifest IS NULL AND error_code IS NOT NULL AND CHAR_LENGTH(error_code) > 0)
        OR (status IN ('UNBOUND', 'UNCHECKED') AND manifest IS NULL AND error_code IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='学员应用接入与最近检查结果';

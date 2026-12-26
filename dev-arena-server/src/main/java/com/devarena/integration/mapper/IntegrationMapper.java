package com.devarena.integration.mapper;

import com.devarena.integration.model.IntegrationRecord;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface IntegrationMapper {

    @Select("""
            SELECT project_id, version, port, status, error_code, manifest, checked_at, duration_ms
            FROM project_integration WHERE project_id = #{projectId}
            """)
    IntegrationRecord find(long projectId);

    /** 写入前已锁定项目并核对版本。每次整体替换快照，避免保留旧地址的检查结果。 */
    @Insert("""
            INSERT INTO project_integration
                (project_id, version, port, status, error_code, manifest, checked_at, duration_ms)
            VALUES (#{projectId}, #{version}, #{port}, #{status}, #{errorCode}, #{manifest}, #{checkedAt}, #{durationMs})
            AS incoming
            ON DUPLICATE KEY UPDATE
                version = incoming.version, port = incoming.port, status = incoming.status,
                error_code = incoming.error_code, manifest = incoming.manifest,
                checked_at = incoming.checked_at, duration_ms = incoming.duration_ms
            """)
    void save(IntegrationRecord record);
}

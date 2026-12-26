package com.devarena.requirement.mapper;

import java.util.List;

import com.devarena.requirement.model.RequirementSource;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** 工具只依赖这两个查询，不开放实体的增删改或跨项目主键查询。 */
@Mapper
public interface RequirementLookupMapper {

    @Select("""
            <script>
            SELECT id, version, status, kind, title, description, TRUE AS current_version
            FROM requirement
            WHERE project_id = #{projectId}
            <if test="confirmedOnly">AND status = 'CONFIRMED'</if>
            <if test="keyword != ''">
                AND (LOCATE(#{keyword}, title) > 0 OR LOCATE(#{keyword}, description) > 0)
            </if>
            ORDER BY id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RequirementSource> search(long projectId, String keyword, boolean confirmedOnly, int limit, int offset);

    @Select("""
            SELECT r.id, rc.version, rc.snapshot->>'$.status' AS status,
                   NULLIF(rc.snapshot->>'$.kind', 'null') AS kind,
                   rc.snapshot->>'$.title' AS title, rc.snapshot->>'$.description' AS description,
                   rc.version = r.version AS current_version
            FROM requirement_change rc
            JOIN requirement r ON r.id = rc.requirement_id
            WHERE r.project_id = #{projectId} AND r.id = #{requirementId}
            ORDER BY rc.version DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<RequirementSource> history(long projectId, long requirementId, int limit, int offset);
}

package com.devarena.project.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.project.entity.Project;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ProjectMapper extends BaseMapper<Project> {

    @Select("""
            <script>
            SELECT * FROM project
            <where>
                <if test="status != null">AND status = #{status}</if>
                <if test="name != null">AND LOCATE(#{name}, name) &gt; 0</if>
                <if test="scenarioId != null">AND scenario_id = #{scenarioId}</if>
            </where>
            ORDER BY updated_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Project> listRecent(Project.Status status, String name, String scenarioId, int offset, int limit);

    @Select("SELECT * FROM project WHERE id = #{id} FOR UPDATE")
    Project lockById(long id);

    @Update("UPDATE project SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    void touch(long id);
}

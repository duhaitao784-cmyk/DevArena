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
            <if test="status != null">WHERE status = #{status}</if>
            ORDER BY updated_at DESC, id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<Project> listRecent(Project.Status status, int offset, int limit);

    @Select("SELECT * FROM project WHERE id = #{id} FOR UPDATE")
    Project lockById(long id);

    @Update("UPDATE project SET updated_at = CURRENT_TIMESTAMP(3) WHERE id = #{id}")
    void touch(long id);
}

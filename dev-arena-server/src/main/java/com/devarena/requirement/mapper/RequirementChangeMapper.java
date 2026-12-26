package com.devarena.requirement.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.requirement.entity.RequirementChange;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RequirementChangeMapper extends BaseMapper<RequirementChange> {

    @Select("""
            SELECT rc.* FROM requirement_change rc
            JOIN requirement r ON r.id = rc.requirement_id
            WHERE r.project_id = #{projectId} AND rc.requirement_id = #{id}
            ORDER BY rc.version DESC LIMIT #{limit} OFFSET #{offset}
            """)
    List<RequirementChange> list(long projectId, long id, int offset, int limit);
}

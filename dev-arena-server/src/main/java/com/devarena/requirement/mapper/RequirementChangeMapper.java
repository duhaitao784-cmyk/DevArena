package com.devarena.requirement.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.requirement.entity.RequirementChange;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RequirementChangeMapper extends BaseMapper<RequirementChange> {

    String PROJECTION = """
            SELECT rc.*, cr.id AS change_request_id FROM requirement_change rc
            JOIN requirement r ON r.id = rc.requirement_id
            LEFT JOIN requirement_change_request cr
              ON cr.requirement_id = rc.requirement_id AND cr.applied_version = rc.version
            WHERE r.project_id = #{projectId} AND rc.requirement_id = #{id}
            """;

    @Select(PROJECTION + " ORDER BY rc.version DESC LIMIT #{limit} OFFSET #{offset}")
    List<RequirementChange> list(long projectId, long id, int offset, int limit);

    @Select(PROJECTION + " AND rc.version = #{version}")
    RequirementChange version(long projectId, long id, int version);
}

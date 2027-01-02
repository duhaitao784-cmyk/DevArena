package com.devarena.requirement.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.requirement.entity.RequirementChangeRequest;
import com.devarena.requirement.entity.RequirementChangeRequest.Status;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RequirementChangeRequestMapper extends BaseMapper<RequirementChangeRequest> {

    String PROJECTION = """
            SELECT cr.*, base.snapshot AS base_snapshot,
                   c.session_id AS source_session_id, m.sequence_no AS source_sequence_no
            FROM requirement_change_request cr
            JOIN requirement_change base
              ON base.requirement_id = cr.requirement_id AND base.version = cr.base_version
            LEFT JOIN message m ON m.project_id = cr.project_id AND m.id = cr.source_message_id
            LEFT JOIN conversation c ON c.id = m.conversation_id
            WHERE cr.project_id = #{projectId}
            """;

    @Select(PROJECTION + " AND cr.id = #{id}")
    RequirementChangeRequest detail(long projectId, long id);

    @Select("<script>" + PROJECTION + """
            <if test="requirementId != null">AND cr.requirement_id = #{requirementId}</if>
            <if test="status != null">AND cr.status = #{status}</if>
            ORDER BY cr.id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RequirementChangeRequest> list(long projectId, Long requirementId, Status status, int offset, int limit);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM requirement_change_request
                           WHERE requirement_id = #{requirementId} AND pending_slot = 1)
            """)
    boolean hasPending(long requirementId);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM requirement_change_request
                           WHERE project_id = #{projectId} AND pending_window = 1)
            """)
    boolean hasPendingWindow(long projectId);

    // 每个项目最多一份窗口申请待审，且审批时会核对前一份生效申请，编号即生效顺序。
    @Select("""
            SELECT id, requirement_id, applied_version, window_from_days, window_to_days FROM requirement_change_request
            WHERE project_id = #{projectId} AND status = 'APPROVED' AND window_to_days IS NOT NULL
            ORDER BY id DESC LIMIT 1
            """)
    RequirementChangeRequest activeWindow(long projectId);

    @Update("""
            UPDATE requirement_change_request
            SET status = #{status}, decision_reason = #{reason}, applied_version = #{appliedVersion},
                decided_at = CURRENT_TIMESTAMP(3)
            WHERE project_id = #{projectId} AND id = #{id} AND base_version = #{version} AND status = 'PENDING'
            """)
    int decide(long projectId, long id, int version, Status status, String reason, Integer appliedVersion);
}

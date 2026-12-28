package com.devarena.requirement.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.model.RequirementContent;
import com.devarena.requirement.model.RequirementDocument;
import com.devarena.requirement.vo.RequirementResponse;
import com.devarena.requirement.vo.RequirementSummaryResponse.SessionProgress;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface RequirementMapper extends BaseMapper<Requirement> {

    String PROJECTION = """
            SELECT r.id, r.project_id, r.title, r.description, r.kind, r.status, r.version,
                   r.source_message_id, r.source_quote, c.session_id AS source_session_id,
                   m.sequence_no AS source_sequence_no, r.created_at, r.updated_at
            FROM requirement r
            LEFT JOIN message m ON m.project_id = r.project_id AND m.id = r.source_message_id
            LEFT JOIN conversation c ON c.id = m.conversation_id
            WHERE r.project_id = #{projectId}
            """;

    @Select("<script>" + PROJECTION + """
            <if test="status != null">AND r.status = #{status}</if>
            ORDER BY r.id DESC LIMIT #{limit} OFFSET #{offset}
            </script>
            """)
    List<RequirementResponse> list(long projectId, Requirement.Status status, int offset, int limit);

    record StatusCount(Requirement.Status status, long amount) {
    }

    @Select("SELECT status, COUNT(*) AS amount FROM requirement WHERE project_id = #{projectId} GROUP BY status")
    List<StatusCount> statusCounts(long projectId);

    // 只取会话内的最新序号，不需要加载全部采访正文。
    @Select("""
            SELECT c.session_id, c.title,
                   COALESCE((SELECT MAX(m.sequence_no) FROM message m WHERE m.conversation_id = c.id), 0)
                       AS latest_sequence,
                   c.extracted_through
              FROM conversation c
             WHERE c.project_id = #{projectId} AND c.session_id = #{sessionId}
            """)
    SessionProgress sessionProgress(long projectId, String sessionId);

    @Select("""
            SELECT r.id, r.version, r.kind, r.title, r.description, cr.id AS change_request_id
            FROM requirement r
            LEFT JOIN requirement_change_request cr
              ON cr.requirement_id = r.id AND cr.applied_version = r.version
            WHERE r.project_id = #{projectId} AND r.status = 'CONFIRMED'
            ORDER BY r.id
            """)
    List<RequirementDocument.Entry> confirmedEntries(long projectId);

    @Select(PROJECTION + " AND r.id = #{id}")
    RequirementResponse detail(long projectId, long id);

    @Update("""
            UPDATE requirement
            SET title = #{content.title}, description = #{content.description}, kind = #{content.kind},
                version = version + 1
            WHERE project_id = #{current.projectId} AND id = #{current.id}
              AND version = #{current.version} AND status = #{current.status} AND status IN ('DRAFT', 'CONFIRMED')
            """)
    int updateContent(RequirementResponse current, RequirementContent content);

    @Update("""
            UPDATE requirement SET status = #{status}, version = version + 1
            WHERE project_id = #{current.projectId} AND id = #{current.id}
              AND version = #{current.version} AND status = #{current.status}
            """)
    int changeStatus(RequirementResponse current, Requirement.Status status);

    @Select("<script>" + PROJECTION + """
            AND r.id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY r.id
            </script>
            """)
    List<RequirementResponse> created(long projectId, List<Long> ids);

    @Select("""
            <script>
            SELECT source_quote FROM requirement WHERE project_id = #{projectId} AND source_quote IN
            <foreach collection="quotes" item="quote" open="(" separator="," close=")">#{quote}</foreach>
            </script>
            """)
    List<String> existingQuotes(long projectId, List<String> quotes);
}

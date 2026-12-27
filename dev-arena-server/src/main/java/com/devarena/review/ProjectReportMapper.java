package com.devarena.review;

import java.time.Instant;
import java.util.List;

import com.devarena.agent.reviewer.ProjectFeedback.Mode;
import com.devarena.review.ProjectReport.Summary;
import com.devarena.scoring.ProjectScore.Status;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface ProjectReportMapper {

    @Insert("""
            INSERT INTO project_review_report (project_id, report_id, format_version, feedback, checksum)
            VALUES (#{projectId}, #{reportId}, #{formatVersion}, #{feedback}, UNHEX(SHA2(CONCAT(report_id, feedback), 256)))
            """)
    void insert(long projectId, String reportId, int formatVersion, String feedback);

    record Anchor(long id, Mode mode, Status status) {
    }

    @Select("""
            SELECT id, mode, score_status AS status
              FROM project_review_report WHERE project_id = #{projectId} AND report_id = #{reportId}
            """)
    Anchor anchor(long projectId, String reportId);

    @Select("""
            <script>
            SELECT report_id, created_at, mode, provider, rules_version, score_status AS status, score, minimum, maximum
              FROM project_review_report WHERE project_id = #{projectId}
            <if test="mode != null">AND mode = #{mode}</if>
            <if test="status != null">AND score_status = #{status}</if>
            <if test="before != null">AND id &lt; #{before}</if>
            ORDER BY id DESC LIMIT #{limit}
            </script>
            """)
    List<Summary> list(long projectId, Mode mode, Status status, Long before, int limit);

    record Stored(String reportId, Instant createdAt, int formatVersion, String feedback) {
    }

    String SNAPSHOT = """
            SELECT report_id, created_at, format_version,
                   IF(checksum = UNHEX(SHA2(CONCAT(report_id, feedback), 256)), feedback, NULL) AS feedback
              FROM project_review_report WHERE project_id = #{projectId}
            """;

    @Select("<script>" + SNAPSHOT + """
            <if test="reportId != null">AND report_id = #{reportId}</if>
            ORDER BY id DESC LIMIT 1
            </script>
            """)
    Stored find(long projectId, String reportId);

    /** 同一次读取两份历史快照。保存顺序与列表一致，同毫秒写入也能区分先后。 */
    @Select(SNAPSHOT + " AND report_id IN (#{fromReportId}, #{toReportId}) ORDER BY id")
    List<Stored> pair(long projectId, String fromReportId, String toReportId);
}

package com.devarena.acceptance;

import java.util.List;

import com.devarena.requirement.entity.Requirement.Kind;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RequirementCaseMapper {

    // 只取当前确认版本。一次查询获取所有关联，避免运行期间逐条读取到不同时间点的设置。
    String CONFIRMED = """
            SELECT r.id AS requirement_id, r.version AS requirement_version, r.title, r.kind,
                   COALESCE(a.mapping_version, 0) AS mapping_version, a.case_ids
            FROM requirement r
            LEFT JOIN requirement_acceptance a
              ON a.project_id = r.project_id AND a.requirement_id = r.id
             AND a.requirement_version = r.version AND a.suite_version = #{suiteVersion}
            WHERE r.project_id = #{projectId} AND r.status = 'CONFIRMED'
            """;

    record Row(long requirementId, int requirementVersion, String title, Kind kind, int mappingVersion, String caseIds) {
    }

    @Select(CONFIRMED + " ORDER BY r.id")
    List<Row> confirmed(long projectId, String suiteVersion);

    @Select(CONFIRMED + " AND r.id = #{requirementId}")
    Row find(long projectId, long requirementId, String suiteVersion);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM requirement_change_request
                WHERE project_id = #{projectId} AND requirement_id = #{requirementId}
                  AND applied_version = #{version} AND status = 'APPROVED' AND window_to_days IS NOT NULL)
            """)
    boolean approvedWindow(long projectId, long requirementId, int version);

    /** 在项目行锁下核对过需求版本和关联版本后，原子替换整组编号。 */
    @Insert("""
            INSERT INTO requirement_acceptance
                (project_id, requirement_id, requirement_version, suite_version, mapping_version, case_ids)
            VALUES (#{projectId}, #{requirementId}, #{requirementVersion}, #{suiteVersion}, #{mappingVersion}, #{caseIds})
            AS incoming
            ON DUPLICATE KEY UPDATE mapping_version = incoming.mapping_version, case_ids = incoming.case_ids
            """)
    void save(long projectId, long requirementId, int requirementVersion, String suiteVersion,
              int mappingVersion, String caseIds);
}

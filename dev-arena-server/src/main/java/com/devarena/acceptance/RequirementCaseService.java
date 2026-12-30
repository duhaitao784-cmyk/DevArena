package com.devarena.acceptance;

import java.util.Arrays;
import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.project.entity.Project;
import com.devarena.project.service.ProjectService;
import com.devarena.requirement.service.RequirementService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
@Profile("mysql")
public class RequirementCaseService {

    private final ProjectService projects;
    private final RequirementService requirements;
    private final RequirementCaseMapper mappings;
    private final ObjectMapper json;

    public RequirementCaseService(ProjectService projects, RequirementService requirements,
                                  RequirementCaseMapper mappings, ObjectMapper json) {
        this.projects = projects;
        this.requirements = requirements;
        this.mappings = mappings;
        this.json = json;
    }

    public record Mapping(long projectId, long requirementId, int requirementVersion, String title,
                          String suiteVersion, int mappingVersion, List<String> caseIds, List<String> suggestedCaseIds) {
    }

    private Mapping mapping(long projectId, RequirementCases row) {
        // 审批内容能明确定位这两条用例。即便需求改名，也只推荐，保留学员自主关联的步骤。
        var suggested = mappings.approvedWindow(projectId, row.requirementId(), row.requirementVersion())
                ? RequirementCases.WINDOW_CASES : row.suggestions();
        return new Mapping(projectId, row.requirementId(), row.requirementVersion(), row.title(),
                StudyRoomSuite.VERSION, row.mappingVersion(), row.caseIds(), suggested);
    }

    @Transactional(readOnly = true)
    public Mapping get(long projectId, long requirementId) {
        requireSuite(projects.get(projectId));
        return mapping(projectId, find(projectId, requirementId));
    }

    @Transactional
    public Mapping replace(long projectId, long requirementId, int requirementVersion, String suiteVersion,
                           int mappingVersion, List<String> caseIds) {
        requireSuite(projects.lockWritable(projectId));
        requirements.confirmed(projectId, requirementId, requirementVersion);
        if (!StudyRoomSuite.VERSION.equals(suiteVersion)) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_SUITE_CHANGED", "验收套件版本已变化，请重新选择用例");
        }
        var current = find(projectId, requirementId);
        if (current.mappingVersion() != mappingVersion) {
            throw new ApiException(HttpStatus.CONFLICT, "MAPPING_VERSION_CONFLICT", "用例关联已变化，请刷新后再提交");
        }
        var ordered = RequirementCases.ordered(caseIds);
        if (current.caseIds().equals(ordered)) {
            return mapping(projectId, current);
        }
        mappings.save(projectId, requirementId, requirementVersion, suiteVersion,
                mappingVersion + 1, json.writeValueAsString(ordered));
        projects.touch(projectId);
        return mapping(projectId, new RequirementCases(requirementId, requirementVersion,
                current.title(), current.kind(), mappingVersion + 1, ordered));
    }

    List<RequirementCases> snapshot(long projectId) {
        return mappings.confirmed(projectId, StudyRoomSuite.VERSION).stream().map(this::decode).toList();
    }

    static void requireSuite(Project project) {
        if (!StudyRoomSuite.current().scenarioId().equals(project.getScenarioId())) {
            throw new ApiException(HttpStatus.CONFLICT, "STUDY_ROOM_REQUIRED", "该项目不属于自习室场景");
        }
    }

    private RequirementCases find(long projectId, long requirementId) {
        var row = mappings.find(projectId, requirementId, StudyRoomSuite.VERSION);
        if (row == null) {
            // 不存在或属于其他项目时由需求模块统一返回 404。
            requirements.detail(projectId, requirementId);
            throw new ApiException(HttpStatus.CONFLICT, "REQUIREMENT_STATUS_CONFLICT", "只能为已确认的需求关联验收用例");
        }
        return decode(row);
    }

    private RequirementCases decode(RequirementCaseMapper.Row row) {
        try {
            List<String> ids = row.caseIds() == null ? List.of() : Arrays.asList(json.readValue(row.caseIds(), String[].class));
            var result = new RequirementCases(row.requirementId(), row.requirementVersion(), row.title(), row.kind(),
                    row.mappingVersion(), ids);
            if (!result.matchesCurrentSuite()) {
                throw new IllegalArgumentException("存在未知用例");
            }
            return result;
        } catch (JacksonException | IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "MAPPING_INVALID", "无法读取需求的用例关联");
        }
    }
}

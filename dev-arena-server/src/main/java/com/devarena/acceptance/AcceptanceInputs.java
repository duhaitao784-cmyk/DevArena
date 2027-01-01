package com.devarena.acceptance;

import java.time.Clock;
import java.util.List;

import com.devarena.common.exception.ChatException;
import com.devarena.integration.model.ApplicationManifest;
import com.devarena.integration.service.IntegrationService;
import com.devarena.project.service.ProjectService;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 读取规则、接入和需求关联时使用同一个数据库快照。事务在向学员应用发送请求前结束。 */
@Service
@Profile("mysql")
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AcceptanceInputs {

    private final ProjectService projects;
    private final ScenarioService scenarios;
    private final IntegrationService integrations;
    private final BookingWindowRules rules;
    private final RequirementCaseService mappings;
    private final Clock clock;

    public AcceptanceInputs(ProjectService projects, ScenarioService scenarios, IntegrationService integrations,
                            BookingWindowRules rules, RequirementCaseService mappings, Clock clock) {
        this.projects = projects;
        this.scenarios = scenarios;
        this.integrations = integrations;
        this.rules = rules;
        this.mappings = mappings;
        this.clock = clock;
    }

    public record Preview(long projectId, BookingWindowRules.Rule bookingWindowRule, StudyRoomSuite suite) {
    }

    public Preview preview(long projectId) {
        var project = projects.get(projectId);
        projects.requireScenarioVersion(project);
        var rule = rules.current(project);
        return new Preview(projectId, rule, StudyRoomSuite.forWindow(rule.maxDaysAhead()));
    }

    public record Snapshot(ApplicationManifest manifest, StudyRoomPlan plan, List<RequirementCases> requirements) {
    }

    public Snapshot capture(long projectId, int version, Long ruleChangeId) {
        var manifest = integrations.requireStudyRoomSuite(projectId, version);
        var scenario = scenarios.findById(manifest.scenarioId()).orElseThrow(ChatException::scenarioNotFound);
        var rule = rules.current(projects.get(projectId));
        rule.checkSource(ruleChangeId);
        return new Snapshot(manifest, StudyRoomPlan.from(scenario, clock, rule), mappings.snapshot(projectId));
    }
}

package com.devarena.acceptance;

import java.time.Clock;

import com.devarena.common.exception.ChatException;
import com.devarena.integration.service.IntegrationService;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class AcceptanceService {

    private final ProjectRunGuard guard;
    private final ScenarioService scenarios;
    private final IntegrationService integrations;
    private final StudyRoomService rooms;
    private final AcceptanceHistory history;
    private final RequirementCaseService mappings;
    private final Clock clock;

    public AcceptanceService(ScenarioService scenarios, IntegrationService integrations, StudyRoomService rooms,
                             AcceptanceHistory history, RequirementCaseService mappings, Clock clock,
                             ProjectRunGuard guard) {
        this.guard = guard;
        this.scenarios = scenarios;
        this.integrations = integrations;
        this.rooms = rooms;
        this.history = history;
        this.mappings = mappings;
        this.clock = clock;
    }

    public record Result(AcceptanceReport report, boolean stored) {
    }

    /** 单实例内按项目互斥，网络请求期间不占用数据库事务或行锁。 */
    public Result run(long projectId, int version) {
        return guard.execute(projectId, ProjectRunGuard.Operation.ACCEPTANCE, () -> {
            var manifest = integrations.requireStudyRoomSuite(projectId, version);
            var scenario = scenarios.findById(manifest.scenarioId()).orElseThrow(ChatException::scenarioNotFound);
            var plan = StudyRoomPlan.from(scenario, clock);
            var snapshot = mappings.snapshot(projectId);
            var report = new StudyRoomRun(rooms, projectId, version, manifest, plan).execute();
            return new Result(report, history.append(report, snapshot));
        });
    }
}

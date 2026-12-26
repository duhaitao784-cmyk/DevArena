package com.devarena.acceptance;

import java.time.Clock;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.integration.service.IntegrationService;
import com.devarena.integration.service.StudyRoomService;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class AcceptanceService {

    private final Set<Long> running = ConcurrentHashMap.newKeySet();
    private final ScenarioService scenarios;
    private final IntegrationService integrations;
    private final StudyRoomService rooms;
    private final Clock clock;

    public AcceptanceService(ScenarioService scenarios, IntegrationService integrations, StudyRoomService rooms, Clock clock) {
        this.scenarios = scenarios;
        this.integrations = integrations;
        this.rooms = rooms;
        this.clock = clock;
    }

    /** 单实例内按项目互斥，网络请求期间不占用数据库事务或行锁。 */
    public AcceptanceReport run(long projectId, int version) {
        if (!running.add(projectId)) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_IN_PROGRESS", "该项目已有验收正在运行");
        }
        try {
            var manifest = integrations.requireStudyRoomSuite(projectId, version);
            var scenario = scenarios.findById(manifest.scenarioId()).orElseThrow(ChatException::scenarioNotFound);
            var plan = StudyRoomPlan.from(scenario, clock);
            return new StudyRoomRun(rooms, projectId, version, manifest, plan).execute();
        } finally {
            running.remove(projectId);
        }
    }
}

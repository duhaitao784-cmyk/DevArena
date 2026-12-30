package com.devarena.acceptance;

import com.devarena.integration.service.StudyRoomService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class AcceptanceService {

    private final ProjectRunGuard guard;
    private final AcceptanceInputs inputs;
    private final StudyRoomService rooms;
    private final AcceptanceHistory history;

    public AcceptanceService(AcceptanceInputs inputs, StudyRoomService rooms, AcceptanceHistory history,
                             ProjectRunGuard guard) {
        this.guard = guard;
        this.inputs = inputs;
        this.rooms = rooms;
        this.history = history;
    }

    public record Result(AcceptanceReport report, boolean stored) {
    }

    /** 单实例内按项目互斥，网络请求期间不占用数据库事务或行锁。 */
    public Result run(long projectId, int version, Long ruleChangeId) {
        return guard.execute(projectId, ProjectRunGuard.Operation.ACCEPTANCE, () -> {
            var input = inputs.capture(projectId, version, ruleChangeId);
            var report = new StudyRoomRun(rooms, projectId, version, input.manifest(), input.plan()).execute();
            return new Result(report, history.append(report, input.requirements()));
        });
    }
}

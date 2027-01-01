package com.devarena.acceptance;

import com.devarena.clienttask.ClientTaskService;
import com.devarena.integration.service.StudyRoomService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("mysql")
public class AcceptanceService {

    private static final Logger log = LoggerFactory.getLogger(AcceptanceService.class);

    private final ProjectRunGuard guard;
    private final AcceptanceInputs inputs;
    private final StudyRoomService rooms;
    private final AcceptanceHistory history;
    private final ClientTaskService tasks;

    public AcceptanceService(AcceptanceInputs inputs, StudyRoomService rooms, AcceptanceHistory history,
                             ProjectRunGuard guard, ClientTaskService tasks) {
        this.guard = guard;
        this.inputs = inputs;
        this.rooms = rooms;
        this.history = history;
        this.tasks = tasks;
    }

    public record Result(AcceptanceReport report, boolean stored) {
    }

    /** 单实例内按项目互斥，网络请求期间不占用数据库事务或行锁。 */
    public Result run(long projectId, int version, Long ruleChangeId) {
        return guard.execute(projectId, ProjectRunGuard.Operation.ACCEPTANCE, () -> {
            var input = inputs.capture(projectId, version, ruleChangeId);
            var report = new StudyRoomRun(rooms, projectId, version, input.manifest(), input.plan()).execute();
            boolean stored = history.append(report, input.requirements());
            if (stored && report.status() == AcceptanceReport.Status.PASSED) {
                try {
                    tasks.afterAcceptance(report);
                } catch (RuntimeException ex) {
                    // 独立事务。来信失败不能让用户重复执行已经完成的业务请求，下次通过会重新核对。
                    log.warn("Unable to issue client task for {} ({})", report.runId(), ex.getClass().getSimpleName());
                }
            }
            return new Result(report, stored);
        });
    }
}

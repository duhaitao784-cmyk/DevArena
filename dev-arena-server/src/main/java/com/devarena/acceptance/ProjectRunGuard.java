package com.devarena.acceptance;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import com.devarena.common.exception.ApiException;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 单个后端实例中，同一项目的验收、交付和演练不能交叉选座、下单或清理。不会跨网络持有数据库锁。 */
@Component
@Profile("mysql")
public class ProjectRunGuard {

    public enum Operation { ACCEPTANCE, INCIDENT, DELIVERY, REGRESSION }

    private final ConcurrentHashMap<Long, Operation> running = new ConcurrentHashMap<>();

    public <T> T execute(long projectId, Operation operation, Supplier<T> task) {
        var current = running.putIfAbsent(projectId, operation);
        if (current == Operation.ACCEPTANCE) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_IN_PROGRESS", "该项目已有验收正在运行");
        }
        if (current == Operation.INCIDENT) {
            throw new ApiException(HttpStatus.CONFLICT, "INCIDENT_IN_PROGRESS", "该项目已有故障演练正在运行");
        }
        if (current == Operation.DELIVERY) {
            throw new ApiException(HttpStatus.CONFLICT, "DELIVERY_IN_PROGRESS", "王经理正在验收交付，请稍后刷新来信");
        }
        if (current == Operation.REGRESSION) {
            throw new ApiException(HttpStatus.CONFLICT, "REGRESSION_IN_PROGRESS", "该项目正在专项复测，请稍后回查练习记录");
        }
        try {
            return task.get();
        } finally {
            running.remove(projectId, operation);
        }
    }
}

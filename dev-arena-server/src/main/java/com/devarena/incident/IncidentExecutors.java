package com.devarena.incident;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.devarena.common.exception.ApiException;
import com.devarena.incident.IncidentCatalog.Action;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/** 菜单、预检和实际执行共用同一份动作注册表。未启用 mysql 时只提供题面。 */
@Component
public class IncidentExecutors {

    private final Map<Action, IncidentExecutor> executors;

    IncidentExecutors(List<IncidentExecutor> available) {
        var actions = new EnumMap<Action, IncidentExecutor>(Action.class);
        for (var executor : available) {
            if (actions.putIfAbsent(executor.action(), executor) != null) {
                throw new IllegalStateException("重复登记演练动作 " + executor.action());
            }
        }
        executors = Map.copyOf(actions);
    }

    boolean supports(Action action) {
        return executors.containsKey(action);
    }

    IncidentExecutor require(Action action) {
        var executor = executors.get(action);
        if (executor == null) {
            throw new ApiException(HttpStatus.CONFLICT, "INCIDENT_EXECUTION_UNAVAILABLE", "当前版本尚不支持执行这道演练");
        }
        return executor;
    }
}

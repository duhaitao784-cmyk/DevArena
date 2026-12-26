package com.devarena.execution.store;

import java.util.ArrayDeque;
import java.util.List;
import java.util.stream.Stream;

import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.model.ExecutionSummary;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;

@Repository
@Profile("!mysql")
public class InMemoryExecutionStore implements ExecutionStore {

    private static final int CAPACITY = 100;
    private final ArrayDeque<ExecutionDetail> recent = new ArrayDeque<>();

    @Override
    public synchronized void save(ExecutionDetail detail, Long conversationId) {
        recent.addFirst(detail);
        if (recent.size() > CAPACITY) {
            recent.removeLast();
        }
    }

    @Override
    public synchronized List<Info> list(Long projectId, ExecutionFilter filter, int offset, int limit) {
        return matching(projectId, filter).skip(offset).limit(limit).toList();
    }

    @Override
    public synchronized ExecutionDetail detail(Long projectId, String executionId) {
        checkScope(projectId);
        return recent.stream().filter(row -> row.execution().executionId().equals(executionId))
                .findFirst().orElseThrow(ExecutionStore::notFound);
    }

    @Override
    public synchronized ExecutionSummary summary(Long projectId, ExecutionFilter filter) {
        return ExecutionSummary.from(matching(projectId, filter).toList());
    }

    private Stream<Info> matching(Long projectId, ExecutionFilter filter) {
        checkScope(projectId);
        return recent.stream().map(ExecutionDetail::execution).filter(filter::matches);
    }

    private void checkScope(Long projectId) {
        if (projectId != null) {
            throw new ApiException(HttpStatus.CONFLICT, "MYSQL_DISABLED", "使用项目执行记录需要启用 mysql Profile");
        }
    }
}

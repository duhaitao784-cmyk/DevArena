package com.devarena.execution.store;

import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.model.ExecutionSummary;
import org.springframework.http.HttpStatus;

public interface ExecutionStore {

    void save(ExecutionDetail detail, Long conversationId);

    List<Info> list(Long projectId, ExecutionFilter filter, int offset, int limit);

    ExecutionDetail detail(Long projectId, String executionId);

    ExecutionSummary summary(Long projectId, ExecutionFilter filter);

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "EXECUTION_NOT_FOUND", "没有找到该执行记录");
    }
}

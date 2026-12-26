package com.devarena.execution.store;

import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.execution.mapper.ExecutionMapper;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Info;
import com.devarena.execution.model.ExecutionDetail.Step;
import com.devarena.execution.model.ExecutionFilter;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.execution.model.ExecutionSummary;
import com.devarena.project.service.ProjectService;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@Profile("mysql")
public class MySqlExecutionStore implements ExecutionStore {

    private final ProjectService projects;
    private final ExecutionMapper records;
    private final ObjectMapper json;

    public MySqlExecutionStore(ProjectService projects, ExecutionMapper records, ObjectMapper json) {
        this.projects = projects;
        this.records = records;
        this.json = json;
    }

    @Override
    public void save(ExecutionDetail detail, Long conversationId) {
        records.insert(detail.execution(), conversationId, json.writeValueAsString(detail.steps()),
                json.writeValueAsString(detail.limits()));
    }

    @Override
    public List<Info> list(Long projectId, ExecutionFilter filter, int offset, int limit) {
        return records.list(scope(projectId), filter, offset, limit);
    }

    @Override
    public ExecutionDetail detail(Long projectId, String executionId) {
        var info = records.find(scope(projectId), executionId);
        if (info == null) {
            throw ExecutionStore.notFound();
        }
        var payload = records.payload(projectId, executionId);
        var steps = json.readValue(payload.steps(), Step[].class);
        // 旧记录没有预算快照，不用当前配置回填历史。
        var limits = payload.budget() == null ? null : json.readValue(payload.budget(), ExecutionLimits.class);
        return new ExecutionDetail(info, List.of(steps), limits);
    }

    @Override
    public ExecutionSummary summary(Long projectId, ExecutionFilter filter) {
        return records.summary(scope(projectId), filter);
    }

    private long scope(Long projectId) {
        if (projectId == null) {
            throw ApiException.invalid("启用 mysql 时请通过项目路径查询执行记录");
        }
        projects.get(projectId);
        return projectId;
    }
}

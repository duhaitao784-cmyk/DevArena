package com.devarena.project.service;

import java.util.List;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.project.dto.CreateProjectRequest;
import com.devarena.project.dto.UpdateProjectRequest;
import com.devarena.project.entity.Project;
import com.devarena.project.mapper.ProjectMapper;
import com.devarena.scenario.model.Scenario;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("mysql")
public class ProjectService {

    private final ProjectMapper projects;
    private final ScenarioService scenarios;

    public ProjectService(ProjectMapper projects, ScenarioService scenarios) {
        this.projects = projects;
        this.scenarios = scenarios;
    }

    @Transactional
    public Project create(CreateProjectRequest request) {
        var scenario = scenarios.findById(request.scenarioId()).orElseThrow(ChatException::scenarioNotFound).scenario();
        return insert(request.name().strip(), scenario);
    }

    /** 旧版聊天请求没有项目 ID。只在首次绑定该会话时创建练习。 */
    public Project createDefault(Scenario scenario) {
        String name = scenario.brief().name();
        if (name.codePointCount(0, name.length()) > 128) {
            name = name.substring(0, name.offsetByCodePoints(0, 128));
        }
        return insert(name, scenario);
    }

    private Project insert(String name, Scenario scenario) {
        var project = new Project();
        project.setName(name);
        project.setScenarioId(scenario.id());
        project.setScenarioRevision(scenario.revision());
        projects.insert(project);
        return get(project.getId());
    }

    public List<Project> list(Project.Status status, String q, String scenarioId, int offset, int limit) {
        // 历史项目即使已没有可用场景版本，也应能按原有的场景编号找回。
        String name = q == null || q.isBlank() ? null : q.strip();
        return projects.listRecent(status, name, scenarioId, offset, limit);
    }

    public Project get(long id) {
        return requireProject(projects.selectById(id));
    }

    public void touch(long id) {
        projects.touch(id);
    }

    @Transactional
    public Project update(long id, UpdateProjectRequest request) {
        if (request.name() == null && request.status() == null) {
            throw ApiException.invalid("请提供项目名称或状态");
        }
        Project project = requireProject(projects.lockById(id));
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw ApiException.invalid("项目名称不能为空");
            }
            project.setName(request.name().strip());
        }
        if (request.status() != null) {
            project.setStatus(request.status());
        }
        projects.updateById(project);
        return get(id);
    }

    /** 仅在短写事务中锁定项目，与归档操作互斥，不跨越模型调用。 */
    public Project lockWritable(long id) {
        return writable(lock(id));
    }

    /** 归档前已经发出的测试请求仍须记录清理结果。调用方在短事务中再次核对可写状态。 */
    public Project lock(long id) {
        return requireProject(projects.lockById(id));
    }

    public Project writable(Project project) {
        if (project.getStatus() == Project.Status.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_ARCHIVED", "项目已归档，恢复项目后才能继续写入");
        }
        requireScenarioVersion(project);
        return project;
    }

    public boolean hasScenarioVersion(Project project) {
        return scenarios.findById(project.getScenarioId())
                .filter(current -> current.scenario().revision() == project.getScenarioRevision()).isPresent();
    }

    /** 只读演练预检也需要核对版本，但允许查看已归档的项目。 */
    public void requireScenarioVersion(Project project) {
        if (!hasScenarioVersion(project)) {
            throw new ApiException(HttpStatus.CONFLICT, "PROJECT_SCENARIO_UNAVAILABLE",
                    "项目原有的场景版本不可用，请恢复对应场景或新建项目");
        }
    }

    private Project requireProject(Project project) {
        if (project == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROJECT_NOT_FOUND", "训练项目不存在");
        }
        return project;
    }
}

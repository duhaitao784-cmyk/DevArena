package com.devarena.acceptance;

import java.util.HashMap;

import com.devarena.common.exception.ApiException;
import com.devarena.common.exception.ChatException;
import com.devarena.project.entity.Project;
import com.devarena.requirement.entity.Requirement;
import com.devarena.requirement.mapper.RequirementChangeRequestMapper;
import com.devarena.requirement.model.BookingWindowChange;
import com.devarena.scenario.model.BusinessRule;
import com.devarena.scenario.service.ScenarioService;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 项目只覆盖预约上限，不修改场景定义，也不从自然语言或学员应用中读取验收标准。 */
@Service
@Profile("mysql")
public class BookingWindowRules {

    private final ScenarioService scenarios;
    private final RequirementChangeRequestMapper requests;

    public BookingWindowRules(ScenarioService scenarios, RequirementChangeRequestMapper requests) {
        this.scenarios = scenarios;
        this.requests = requests;
    }

    public record Rule(int maxDaysAhead, long ruleChangeId, Long requirementId, Integer requirementVersion) {
        public boolean matches(AcceptanceReport report) {
            // V10 及以前没有参数快照，只有从未批准过规则变更的项目才能沿用原报告。
            if (report.ruleChangeId() == null) {
                return ruleChangeId == 0;
            }
            return ruleChangeId == report.ruleChangeId() && maxDaysAhead == report.maxDaysAhead();
        }

        void checkSource(Long expected) {
            if (expected != null && expected != ruleChangeId) {
                throw stale();
            }
        }
    }

    public Rule current(Project project) {
        RequirementCaseService.requireSuite(project);
        var scenario = scenarios.findById(project.getScenarioId()).orElseThrow(ChatException::scenarioNotFound);
        int original = StudyRoomPlan.defaultDays(scenario);
        var source = requests.activeWindow(project.getId());
        return source == null ? new Rule(original, 0, null, null)
                : new Rule(source.getWindowToDays(), source.getId(), source.getRequirementId(), source.getAppliedVersion());
    }

    /** 只替换本轮已问到的数值。公共场景、原访谈和其他项目仍保留各自的原文。 */
    public BusinessRule forInterview(long projectId, BusinessRule topic) {
        if (!"booking-window".equals(topic.id()) || topic.kind() != BusinessRule.RuleKind.CONSTRAINT) {
            return topic;
        }
        var source = requests.activeWindow(projectId);
        if (source == null) {
            return topic;
        }
        var params = new HashMap<>(topic.params());
        params.put("maxDaysAhead", source.getWindowToDays());
        return new BusinessRule(topic.id(), topic.topic(), topic.kind(), topic.disclosure(),
                topic.examples(), topic.keywords(), topic.statement(), params);
    }

    /** 提交和批准都在项目锁内复核。驳回不依赖现行参数。 */
    public void validate(Project project, Requirement.Kind kind, BookingWindowChange change) {
        if (kind != Requirement.Kind.CONSTRAINT) {
            throw ApiException.invalid("调整预约上限时，请将拟议类型设为约束");
        }
        var rule = current(project);
        rule.checkSource(change.baseChangeId());
        if (change.fromDays() != rule.maxDaysAhead()) {
            throw stale();
        }
        if (change.toDays() == rule.maxDaysAhead()) {
            throw ApiException.invalid("新的预约上限必须与当前天数不同");
        }
    }

    private static ApiException stale() {
        return new ApiException(HttpStatus.CONFLICT, "ACCEPTANCE_RULE_CHANGED",
                "项目的预约上限已变化，请刷新并核对当前验收规则");
    }
}

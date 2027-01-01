package com.devarena.evaluation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.execution.model.ExecutionLimits;
import com.devarena.requirement.entity.Requirement.Kind;
import com.devarena.tool.requirement.RequirementTools;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** 预期结果随代码独立维护。不能从被测场景或工具的实际回答反推期望。 */
record EvaluationSuite(String version, List<Case> cases) {

    static EvaluationSuite load() throws IOException {
        var resource = new ClassPathResource("evaluation/cases.json");
        return JsonMapper.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build().readValue(resource.getContentAsString(StandardCharsets.UTF_8), EvaluationSuite.class);
    }

    EvaluationSuite {
        Assert.hasText(version, "缺少评测集版本");
        Assert.notEmpty(cases, "评测集不能为空");
        cases = List.copyOf(cases);
        var ids = new HashSet<String>();
        for (var item : cases) {
            Assert.isTrue(ids.add(item.id()), "评测用例 ID 重复 " + item.id());
        }
    }

    record Case(String id, String title, String scenarioId, Operation operation, String question,
                String reply, Integer maxModelCalls, Integer maxToolCalls, Expected expected) {

        Case {
            Assert.isTrue(id != null && id.matches("[a-z][a-z0-9-]{0,63}"), "评测用例 ID 不合法");
            Assert.hasText(title, id + " 缺少标题");
            Assert.hasText(scenarioId, id + " 缺少场景");
            Assert.hasText(question, id + " 缺少问题");
            Assert.notNull(operation, id + " 缺少操作");
            Assert.notNull(expected, id + " 缺少预期结果");
            Assert.isTrue(maxModelCalls == null || maxModelCalls > 0, id + " 模型额度不合法");
            Assert.isTrue(maxToolCalls == null || maxToolCalls >= 0, id + " 工具额度不合法");
            boolean extract = operation == Operation.EXTRACT_REQUIREMENTS;
            boolean ask = operation == Operation.ASK_REQUIREMENTS;
            Assert.isTrue(operation != Operation.REVIEW_DELIVERY || "study-room".equals(scenarioId),
                    id + " 交付评语只使用自习室的固定试订结果");
            Assert.isTrue(operation != Operation.REVIEW_PROJECT || "study-room".equals(scenarioId),
                    id + " 项目评审用例只使用自习室的固定评分依据");
            if (ask) {
                EvaluationRequirements.project(scenarioId);
            }
            Assert.isTrue(extract == StringUtils.hasText(reply), id + " 仅单独提取需要固定甲方回答");
            Assert.isTrue((extract || operation == Operation.INTERVIEW) == (expected.draftKinds() != null),
                    id + " 提取和联合采访须指定草稿类型列表");
            Assert.isTrue((ask && expected.status() == Status.SUCCEEDED) == (expected.sources() != null),
                    id + " 成功的问答须指定引用列表");
            Assert.isTrue(ask || expected.tools().isEmpty(), id + " 仅需求问答允许查询工具");
            Assert.isTrue(!ask || expected.status() != Status.SUCCEEDED || !expected.tools().isEmpty(),
                    id + " 成功的需求问答必须指定工具");
            Assert.isTrue(expected.status() == Status.FAILED || !expected.facts().isEmpty()
                    || extract && expected.draftKinds().isEmpty(), id + " 缺少回答要点");
        }

        ExecutionLimits limits(ExecutionLimits server) {
            return new ExecutionLimits(
                    maxModelCalls == null ? server.maxModelCalls() : Math.min(maxModelCalls, server.maxModelCalls()),
                    maxToolCalls == null ? server.maxToolCalls() : Math.min(maxToolCalls, server.maxToolCalls()),
                    server.maxTotalTokens(), server.maxOutputTokens(), server.timeoutMs());
        }
    }

    record Expected(Status status, Integer models, String errorCode, List<List<String>> facts,
                    List<String> forbidden, List<String> tools, List<String> sources, List<Kind> draftKinds) {

        Expected {
            Assert.isTrue(status == Status.SUCCEEDED || status == Status.SKIPPED || status == Status.FAILED,
                    "缺少有效的预期状态");
            Assert.isTrue((status == Status.FAILED) == StringUtils.hasText(errorCode), "失败用例须指定错误码");
            Assert.isTrue(models != null && models >= 0, "缺少预期模型调用次数");
            facts = facts == null ? List.of() : facts.stream().map(List::copyOf).toList();
            forbidden = forbidden == null ? List.of() : List.copyOf(forbidden);
            tools = tools == null ? List.of() : List.copyOf(tools);
            Assert.isTrue(facts.stream().allMatch(group -> !group.isEmpty() && group.stream().allMatch(StringUtils::hasText))
                    && forbidden.stream().allMatch(StringUtils::hasText), "回答要点或禁止内容不能为空");
            Assert.isTrue(Set.of(RequirementTools.SEARCH, RequirementTools.HISTORY, RequirementTools.CONFIRMED)
                    .containsAll(tools), "包含未知的预期工具");
            if (sources != null) {
                sources = List.copyOf(sources);
                Assert.isTrue(sources.stream().allMatch(ref -> ref.matches("[1-9][0-9]*@[1-9][0-9]*"))
                        && Set.copyOf(sources).size() == sources.size(), "引用须为互不重复的 编号@版本");
            }
            if (draftKinds != null) {
                draftKinds = List.copyOf(draftKinds);
            }
        }
    }
}

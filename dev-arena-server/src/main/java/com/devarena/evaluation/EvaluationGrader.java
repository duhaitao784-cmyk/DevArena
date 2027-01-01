package com.devarena.evaluation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.devarena.agent.reviewer.ProjectFeedback;
import com.devarena.evaluation.EvaluationReport.Check;
import com.devarena.evaluation.EvaluationReport.Result;
import com.devarena.evaluation.EvaluationSuite.Case;
import com.devarena.execution.model.ExecutionDetail;
import com.devarena.execution.model.ExecutionDetail.Kind;
import com.devarena.execution.model.ExecutionDetail.Operation;
import com.devarena.execution.model.ExecutionDetail.Status;
import com.devarena.requirement.model.RequirementCandidate;
import com.devarena.requirement.vo.RequirementAnswer;

/** 确定性的规则判分。不再调用模型，执行失败也必须核对实际发生的模型和工具调用。 */
final class EvaluationGrader {

    record Output(String text, List<RequirementCandidate> drafts, RequirementAnswer answer,
                  ProjectFeedback feedback) {
        static final Output EMPTY = new Output("", List.of(), null);

        Output(String text, List<RequirementCandidate> drafts, RequirementAnswer answer) {
            this(text, drafts, answer, null);
        }
    }

    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}\\p{Cf}]+");
    private static final String DIGIT = "[\\p{Nd}零〇一二两三四五六七八九十百千万亿]";

    private EvaluationGrader() {
    }

    static Result grade(Case item, Output output, ExecutionDetail detail, boolean live) {
        var checks = new ArrayList<Check>();
        var expected = item.expected();
        var info = detail.execution();
        var limits = detail.limits();
        var calls = detail.steps().stream().flatMap(step -> step.calls().stream()).toList();
        var tools = calls.stream().filter(call -> call.type() == Kind.TOOL).map(ExecutionDetail.Call::name).toList();
        checks.add(new Check("OUTCOME", expected.status() == info.status()
                && Objects.equals(expected.errorCode(), info.errorCode()),
                "预期 " + expected.status() + (expected.errorCode() == null ? "" : " / " + expected.errorCode())));
        var agents = detail.steps().stream().map(ExecutionDetail.Step::agentId).toList();
        var expectedAgents = switch (item.operation()) {
            case CHAT, STREAM_CHAT, REVIEW_DELIVERY -> List.of("client");
            case ASK_REQUIREMENTS, EXTRACT_REQUIREMENTS -> List.of("requirement-analyst");
            case INTERVIEW -> List.of("client", "requirement-analyst");
            case REVIEW_PROJECT -> List.of("project-reviewer");
        };
        checks.add(new Check("AGENTS", agents.equals(expectedAgents), "实际角色顺序 " + agents));
        // 演示提取和评审在本地完成，真实模式分别额外请求一次模型。
        boolean modelStep = expected.draftKinds() != null || item.operation() == Operation.REVIEW_PROJECT
                || item.operation() == Operation.REVIEW_DELIVERY;
        int models = expected.models() + (live && modelStep ? 1 : 0);
        checks.add(new Check("MODEL_CALLS", models == info.modelCalls(), "预期调用模型 " + models + " 次"));
        checks.add(new Check("TOOLS", expected.tools().equals(tools), "预期工具顺序 " + expected.tools()));
        checks.add(new Check("BUDGET", info.modelCalls() <= limits.maxModelCalls()
                && info.toolCalls() <= limits.maxToolCalls() && info.durationMs() <= limits.timeoutMs(),
                "核对模型、工具次数上限和执行时限"));
        if (!calls.isEmpty()) {
            checks.add(new Check("CALL_STATUS", calls.stream().allMatch(call -> call.status() == Status.SUCCEEDED),
                    "已发起的调用均应正常完成"));
        }
        if (info.totalTokens() != null) {
            boolean within = info.totalTokens() <= limits.maxTotalTokens()
                    && calls.stream().allMatch(c -> c.usage() == null || c.usage().outputTokens() <= limits.maxOutputTokens());
            checks.add(new Check("REPORTED_TOKENS", within, "核对已上报用量和单次输出上限"));
        }

        if (item.operation() != Operation.EXTRACT_REQUIREMENTS) {
            checkText(checks, item, output.text(), "ANSWER");
        }
        if (expected.draftKinds() != null) {
            var kinds = output.drafts().stream().map(RequirementCandidate::kind).sorted().toList();
            checks.add(new Check("DRAFT_KINDS", kinds.equals(expected.draftKinds().stream().sorted().toList()),
                    "预期草稿 " + expected.draftKinds() + "，实际 " + kinds));
            String drafts = output.drafts().stream().map(RequirementCandidate::description).collect(Collectors.joining("。"));
            checkText(checks, item, drafts, "DRAFT");
        }
        if (expected.sources() != null) {
            checks.add(new Check("SOURCES", validSources(item, output.answer(), tools),
                    "核对所属项目、引用版本、记录原文和工具回执"));
        }
        if (item.operation() == Operation.REVIEW_PROJECT) {
            checks.add(new Check("REVIEW_EVIDENCE", EvaluationReview.valid(item.id(), output.feedback()),
                    EvaluationReview.isDelivery(item.id()) ? "核对甲方返工与修复依据，保持原有评分"
                            : "新版本仍待评，建议须指向当前需求覆盖记录"));
        }
        return new Result(item.id(), item.title(), item.scenarioId(), item.operation(),
                checks.stream().allMatch(Check::passed), info.status(), info.errorCode(), info.durationMs(),
                info.modelCalls(), tools, info.reportedCalls(), info.totalTokens(), limits, List.copyOf(checks));
    }

    private static boolean validSources(Case item, RequirementAnswer answer, List<String> tools) {
        long projectId = EvaluationRequirements.project(item.scenarioId());
        return answer != null && answer.projectId() == projectId
                && EvaluationRequirements.rows(projectId).containsAll(answer.sources())
                && answer.sources().stream().map(row -> row.id() + "@" + row.version()).sorted().toList()
                    .equals(item.expected().sources().stream().sorted().toList())
                && answer.toolCalls().stream().map(RequirementAnswer.ToolCall::name).toList().equals(tools);
    }

    private static void checkText(List<Check> checks, Case item, String value, String target) {
        String text = normalize(value);
        var facts = item.expected().facts();
        if (!facts.isEmpty()) {
            var missing = new ArrayList<Integer>();
            for (int i = 0; i < facts.size(); i++) {
                if (facts.get(i).stream().noneMatch(term -> contains(text, term))) {
                    missing.add(i + 1);
                }
            }
            checks.add(new Check(target + "_FACTS", missing.isEmpty(),
                    missing.isEmpty() ? "命中全部 " + facts.size() + " 组要点" : "缺少要点组 " + missing));
        }
        var forbidden = item.expected().forbidden();
        if (!forbidden.isEmpty()) {
            long hits = forbidden.stream().filter(term -> contains(text, term)).count();
            checks.add(new Check(target + "_FORBIDDEN", hits == 0, "命中 " + hits + " 项禁止内容"));
        }
    }

    private static String normalize(String text) {
        return SPACES.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).replaceAll("");
    }

    // 允许全角字符和空格差异，避免把 17 天认作 7 天、1200 认作 120。
    private static boolean contains(String text, String term) {
        String key = normalize(term);
        if (key.isEmpty()) {
            return false;
        }
        String prefix = key.substring(0, 1).matches(DIGIT) ? "(?<!" + DIGIT + ")(?<!\\p{Nd}\\.)" : "";
        String suffix = key.substring(key.length() - 1).matches(DIGIT) ? "(?!" + DIGIT + ")(?!\\.\\p{Nd})" : "";
        return Pattern.compile(prefix + Pattern.quote(key) + suffix).matcher(text).find();
    }
}

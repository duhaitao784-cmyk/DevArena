package com.devarena.agent.reviewer;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;

import com.devarena.acceptance.CoverageReport;
import com.devarena.agent.reviewer.ProjectFeedback.NextStep;
import com.devarena.agent.reviewer.ProjectFeedback.Strength;
import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.clienttask.RegressionChecklist;
import com.devarena.clienttask.RegressionNotebook.Practice;
import com.devarena.review.ProjectReview;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ProjectScore.Item;
import com.devarena.scoring.ScoringRules.Area;
import com.devarena.scoring.ScoringRules.Metric;

import static com.devarena.scoring.ScoringRules.Metric.ACCEPTANCE_CHECKS;
import static com.devarena.scoring.ScoringRules.Metric.CHANGE_RESOLUTION;
import static com.devarena.scoring.ScoringRules.Metric.INCIDENT_RESULTS;
import static com.devarena.scoring.ScoringRules.Metric.REQUIREMENT_REVIEW;
import static com.devarena.scoring.ScoringRules.Metric.REQUIREMENT_VERIFICATION;
import static com.devarena.scoring.ScoringRules.Metric.SOURCE_TRACE;
import static com.devarena.scoring.ScoringRules.Metric.TURN_ANALYSIS;

/** 先根据同一份评分选定可引用的事实和练习顺序，再让评审员撰写评语。 */
final class ReviewPlan {

    private final EnumMap<Metric, Item> items = new EnumMap<>(Metric.class);
    private final EnumMap<Metric, Area> areas = new EnumMap<>(Metric.class);
    private final List<Strength> strengths = new ArrayList<>();
    private final List<NextStep> steps = new ArrayList<>();

    private ReviewPlan(ProjectScore score) {
        for (var dimension : score.dimensions()) {
            for (var item : dimension.items()) {
                items.put(item.id(), item);
                areas.put(item.id(), dimension.id());
            }
        }
    }

    static ProjectFeedback prepare(ProjectScore score, ProjectFeedback.Mode mode, DeliveryReview delivery,
                                   Practice practice, RegressionChecklist.Summary regression) {
        String skip = switch (score.status()) {
            case NO_EVIDENCE -> "还没有可评审的记录。先完成一次甲方采访，再查看提取出的需求。";
            case UNSUPPORTED -> "当前场景版本或配套验证能力不可用。请先核对项目复盘中的提示。";
            case REVIEW_REQUIRED -> "当前记录涉及清理疑点。请先核对原始回执、预约取消和座位恢复情况。";
            case PARTIAL, SCORED -> null;
        };
        String agent = ProjectReviewerAgent.ROLE.info().id();
        if (skip != null) {
            return new ProjectFeedback(agent, mode, null, ProjectFeedback.Status.SKIPPED, score, skip, List.of(), List.of(), null);
        }
        var plan = new ReviewPlan(score);
        plan.selectStrengths();
        plan.chooseActions(score.verification());
        var lead = plan.steps.getFirst();
        String summary = switch (score.status()) {
            case PARTIAL -> "仍有事项待评。建议先" + lead.goal() + "，再核对剩余的验证依据。";
            case SCORED -> plan.hasFailure() ? "已有明确失分项。建议先" + lead.goal() + "。"
                    : "本轮适用指标均已有结论，建议把已验证的行为保留为回归检查。";
            default -> throw new IllegalStateException("无法评审的项目状态");
        };
        var advice = DeliveryAdvice.prepare(delivery, practice, regression);
        if (advice != null && (advice.task().attempts() > 0 || advice.task().stage() == Stage.READY)) {
            summary = advice.evidence() + "建议" + advice.goal() + "。";
        }
        return new ProjectFeedback(agent, ProjectFeedback.Mode.DEMO, "demo", ProjectFeedback.Status.GENERATED,
                score, summary, plan.strengths, plan.steps, advice);
    }

    private boolean hasFailure() {
        return items.values().stream().anyMatch(item -> item.counts() != null && item.counts().missed() > 0);
    }

    private void selectStrengths() {
        var seen = EnumSet.noneOf(Area.class);
        for (var id : List.of(REQUIREMENT_VERIFICATION, INCIDENT_RESULTS, SOURCE_TRACE, CHANGE_RESOLUTION,
                ACCEPTANCE_CHECKS, REQUIREMENT_REVIEW, TURN_ANALYSIS)) {
            var item = items.get(id);
            var counts = item.counts();
            if (counts == null || counts.total() == 0 || counts.met() != counts.total() || !seen.add(areas.get(id))) {
                continue;
            }
            String comment = switch (id) {
                case REQUIREMENT_VERIFICATION -> "当前确认的需求都有匹配版本的通过记录，复核时能把约定和实际行为对应起来。";
                case INCIDENT_RESULTS -> "同一验收基线下的各题都有通过记录，便于以后判断修改是否引入退化。";
                case SOURCE_TRACE -> "已确认需求保留了消息和引文，后续变更时可以回到原话核对边界。";
                case CHANGE_RESOLUTION -> "变更申请都已作出决定，可以沿审批记录追踪哪些约定仍然生效。";
                case ACCEPTANCE_CHECKS -> "本轮自动检查均已通过，后续可以据此比较实现变化。";
                case REQUIREMENT_REVIEW -> "现有需求都经过审核，能区分已接受和已驳回的内容。";
                case TURN_ANALYSIS -> "已完成问答的分析，可以对照甲方原话检查是否遗漏了例外条件。";
            };
            strengths.add(new Strength(id, item.detail(), item.source(), comment));
            if (strengths.size() == 2) {
                break;
            }
        }
    }

    private void chooseActions(ProjectReview.Verification current) {
        addFailures(current);
        addRequirementActions();
        addVerificationActions(current);
        addDrillActions(current);
        if (steps.isEmpty()) {
            add(INCIDENT_RESULTS, "保留回归验证依据", "保存本轮验收和演练编号，下次修改后用新基线复查相同业务行为。",
                    "可以按同一题目对照前后两次结果，说明行为是否发生变化。");
        }
    }

    private void addFailures(ProjectReview.Verification current) {
        var checks = items.get(ACCEPTANCE_CHECKS).counts();
        var drills = current.incidents();
        var coverage = current.coverage();
        if (checks.missed() > 0) {
            add(ACCEPTANCE_CHECKS, "定位验收失败项", "从失败检查的期望和实际回执找出最小复现条件，在训练应用中修复后复测。",
                    "新验收中原失败项通过，并且没有新增失败或清理疑点。");
        }
        if (drills.failed() > 0) {
            add(INCIDENT_RESULTS, "复现失败的演练", "对照失败题的请求、回执和清理情况定位差异，修复后按预检要求复测。",
                    "同一题最近一次演练通过，且清理结果已核实。");
        }
        if (coverage.failed() > 0) {
            add(REQUIREMENT_VERIFICATION, "核对验证失败的需求", "逐条比较当前需求、关联用例及失败回执，确认差异来自关联还是实现。",
                    "复测后对应需求版本的验证状态为通过。");
        }
    }

    private void addRequirementActions() {
        var turns = items.get(TURN_ANALYSIS).counts();
        var review = items.get(REQUIREMENT_REVIEW).counts();
        var trace = items.get(SOURCE_TRACE).counts();
        var changes = items.get(CHANGE_RESOLUTION).counts();
        if (trace.missed() > 0) {
            add(SOURCE_TRACE, "核实缺少出处的需求", "回看原始会话和需求版本。无法定位确切出处时向甲方重新求证，不补写猜测的引文。",
                    "能够出示真实原话，或明确记录证据缺口和待确认的问题。");
        }
        if (turns.total() == 0) {
            add(TURN_ANALYSIS, "补充甲方采访", "围绕一个真实业务流程询问正常做法，再追问一次异常情况。",
                    "项目中有完整问答，并能找到相应分析记录。");
        } else if (turns.pending() > 0) {
            add(TURN_ANALYSIS, "分析已保存的问答", "从待分析会话继续提取，避免重复发送已经收到回答的问题。",
                    "复盘中的待分析轮数归零，再对照甲方原话复核草稿。");
        }
        if (review.pending() > 0) {
            add(REQUIREMENT_REVIEW, "审核需求草稿", "对照引文核实适用条件和例外，分别确认有依据的需求或驳回误提取内容。",
                    "草稿均有审核决定，已确认内容可对应到原话。");
        } else if (trace.total() == 0 && turns.met() > 0 && turns.pending() == 0) {
            add(REQUIREMENT_REVIEW, "厘清可确认的需求", "请甲方用实际例子说明业务规则和边界，确认有明确依据的约定。",
                    "出现可追溯的已确认需求，再判断哪些行为可以自动验证。");
        }
        if (changes != null && changes.pending() > 0) {
            add(CHANGE_RESOLUTION, "处理待审的变更申请", "比较申请与当前生效版本的差异及影响，给出批准或驳回决定。",
                    "待审申请已处理，批准时还能查到新版本和需要复测的范围。");
        }
    }

    private void addVerificationActions(ProjectReview.Verification current) {
        var checks = items.get(ACCEPTANCE_CHECKS).counts();
        var coverage = current.coverage();
        if (coverage.uncovered() > 0 && coverage.failed() == 0) {
            add(REQUIREMENT_VERIFICATION, "核对当前版本的用例关联", "为可自动验证的需求选择真正匹配的边界用例。无法自动验证的部分保留待评。",
                    "可验证项已关联到当前版本，重新验收后能够回查对应结果。");
        }
        if (coverage.reason() == CoverageReport.Reason.RULE_CHANGED) {
            add(ACCEPTANCE_CHECKS, "按新预约上限复测", "核对获批的预约天数，更新学员应用后检查连接并重新验收。",
                    "预约窗口末日可查询，超出一天的请求被拒绝，测试预约已清理。");
        } else if (current.state() == ProjectReview.State.STALE) {
            add(ACCEPTANCE_CHECKS, "更新失效的验收依据", "核对接入、应用和套件版本，确认训练应用匹配后重新验收。",
                    "复盘采用当前验收报告，旧报告只作历史参考。");
        } else if (current.state() == ProjectReview.State.NOT_RUN && coverage.total() > 0) {
            add(ACCEPTANCE_CHECKS, "建立验收基线", "核对需求关联后检查训练应用的接入状态，执行正常验收。",
                    "可以查看本轮逐项回执和清理结果，并核对当前需求的验证情况。");
        } else if (checks.pending() > 0 && checks.missed() == 0 && checks.total() > 0) {
            add(ACCEPTANCE_CHECKS, "查清验收受阻的原因", "查看最早阻塞或跳过的检查，恢复其依赖条件后再执行验收。",
                    "相关检查有明确的业务结论，清理结果已核实。");
        }
        if (coverage.notRun() > 0 && current.state() == ProjectReview.State.CURRENT) {
            add(REQUIREMENT_VERIFICATION, "用已关联的用例复测当前需求版本", "保留已有用例关联，执行新的验收，核对新报告是否包含本版需求。",
                    "新报告的需求快照与当前版本和用例关联一致，并已有验证结论。");
        } else if (coverage.blocked() > 0) {
            add(REQUIREMENT_VERIFICATION, "排查需求验证阻塞", "从覆盖明细查看阻塞的关联用例，恢复其前置条件后复测。",
                    "当前需求能在报告中对应到明确的检查结果。");
        }
    }

    private void addDrillActions(ProjectReview.Verification current) {
        var drills = current.incidents();
        var checks = items.get(ACCEPTANCE_CHECKS).counts();
        var coverage = current.coverage();
        if (drills.blocked() > 0) {
            add(INCIDENT_RESULTS, "核对演练前置条件", "从受阻题的预检和报告检查所需能力与验收基线，恢复条件后再演练。",
                    "题目不再受阻，能够核对实际触发与清理情况。");
        } else if (drills.notRun() > 0 && drills.acceptanceRunId() != null && checks.pending() == 0
                && checks.missed() == 0 && coverage.notRun() == 0 && coverage.uncovered() == 0) {
            add(INCIDENT_RESULTS, "补齐未执行的演练", "从当前基线的未执行题目中选取已就绪的题目，逐题核对异常回执和清理结果。",
                    "同一验收基线下每道题都有明确结论，清理结果已核实。");
        }
    }

    /** 已证实的失败优先。同一指标只给一个建议，按依赖顺序保留前三项。 */
    private void add(Metric metric, String goal, String action, String verify) {
        if (steps.size() == 3 || steps.stream().anyMatch(step -> step.metric() == metric)) {
            return;
        }
        var item = items.get(metric);
        steps.add(new NextStep(steps.size() + 1, metric, item.detail(), item.source(), goal, action, verify));
    }
}

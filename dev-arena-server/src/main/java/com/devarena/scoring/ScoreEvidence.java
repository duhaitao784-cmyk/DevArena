package com.devarena.scoring;

import com.devarena.acceptance.CoverageReport;
import com.devarena.incident.IncidentReview;
import com.devarena.review.ProjectReview;
import com.devarena.scoring.ProjectScore.Counts;
import com.devarena.scoring.ProjectScore.Item;
import com.devarena.scoring.ProjectScore.Points;
import com.devarena.scoring.ProjectScore.State;
import com.devarena.scoring.ScoringRules.Rule;

/** 将复盘中的计数转换成各项评分依据。只引用本项目的查询路径，不复制对话和学员业务数据。 */
final class ScoreEvidence {

    private final ProjectReview review;
    private final String base;

    ScoreEvidence(ProjectReview review) {
        this.review = review;
        this.base = "/api/v1/projects/" + review.project().id();
    }

    Item evaluate(Rule rule) {
        var turns = review.interviews();
        var requirements = review.requirements();
        var changes = review.changes();
        return switch (rule.id()) {
            case TURN_ANALYSIS -> count(rule, turns.turns(), turns.analyzed(), 0, turns.pending(),
                    turns.turns() == 0 ? "尚无完整问答。" : "已分析 " + turns.analyzed() + " 轮，待分析 " + turns.pending() + " 轮。",
                    "/review");
            case REQUIREMENT_REVIEW -> count(rule, requirements.total(), requirements.confirmed() + requirements.rejected(),
                    0, requirements.drafts(), requirements.total() == 0 ? "尚无需求记录。"
                            : "确认 " + requirements.confirmed() + " 条，驳回 " + requirements.rejected()
                            + " 条，待审核 " + requirements.drafts() + " 条。", "/requirements");
            case SOURCE_TRACE -> count(rule, requirements.confirmed(), requirements.confirmedWithSource(),
                    requirements.confirmed() - requirements.confirmedWithSource(), 0,
                    requirements.confirmed() == 0 ? "尚无已确认需求。"
                            : "已确认的 " + requirements.confirmed() + " 条需求中有 " + requirements.confirmedWithSource()
                            + " 条保留了原始消息编号和引文。", "/requirements?status=CONFIRMED");
            case CHANGE_RESOLUTION -> changes.total() == 0
                    ? exclude(rule, State.NOT_APPLICABLE, "项目没有变更申请，此项不参与折算。", "/change-requests")
                    : count(rule, changes.total(), changes.approved() + changes.rejected(), 0, changes.pending(),
                            "批准 " + changes.approved() + " 份，驳回 " + changes.rejected()
                                    + " 份，待审 " + changes.pending() + " 份。", "/change-requests");
            case ACCEPTANCE_CHECKS, REQUIREMENT_VERIFICATION, INCIDENT_RESULTS -> verification(rule);
        };
    }

    private Item verification(Rule rule) {
        return switch (review.verification().state()) {
            case SCENARIO_UNAVAILABLE -> exclude(rule, State.UNAVAILABLE, "项目原场景版本不可用。", "/review");
            case NO_SUITE -> exclude(rule, State.UNAVAILABLE, "当前场景没有适用的验收套件。", "/review");
            default -> switch (rule.id()) {
                case ACCEPTANCE_CHECKS -> acceptance(rule);
                case REQUIREMENT_VERIFICATION -> coverage(rule);
                case INCIDENT_RESULTS -> incidents(rule);
                default -> throw new IllegalArgumentException("未知验证指标 " + rule.id());
            };
        };
    }

    private Item acceptance(Rule rule) {
        var current = review.verification();
        var run = current.acceptance();
        if (run == null) {
            boolean stale = current.state() == ProjectReview.State.STALE;
            var message = stale && current.coverage().reason() == CoverageReport.Reason.RULE_CHANGED
                    ? "预约上限已变更，须按新规则重新验收。" : stale ? "最近一次验收已失效，请核对版本。" : "尚未执行自动验收。";
            return count(rule, 0, 0, 0, 0, message,
                    stale ? "/acceptance/runs/" + current.latestRunId() : "/acceptance/runs");
        }
        return count(rule, run.total(), run.passed(), run.failed(), run.blocked() + run.skipped(),
                "通过 " + run.passed() + " 项，失败 " + run.failed() + " 项，阻塞 " + run.blocked()
                        + " 项，跳过 " + run.skipped() + " 项。", "/acceptance/runs/" + run.runId());
    }

    private Item coverage(Rule rule) {
        var coverage = review.verification().coverage();
        return count(rule, coverage.total(), coverage.passed(), coverage.failed(),
                coverage.uncovered() + coverage.notRun() + coverage.blocked(),
                coverage.total() == 0 ? "尚无已确认需求。"
                        : "通过 " + coverage.passed() + " 条，失败 " + coverage.failed() + " 条，阻塞 " + coverage.blocked()
                        + " 条，未验证 " + coverage.notRun() + " 条，未关联 " + coverage.uncovered() + " 条。",
                "/acceptance/coverage");
    }

    private Item incidents(Rule rule) {
        var drills = review.verification().incidents();
        String path = "/incidents/review";
        if (drills.status() == IncidentReview.Status.NO_CATALOG) {
            return exclude(rule, State.UNAVAILABLE, "当前场景没有演练目录。", path);
        }
        if (drills.asOfRunId() != null) {
            path += "?asOfRunId=" + drills.asOfRunId();
        }
        return count(rule, drills.total(), drills.passed(), drills.failed(), drills.blocked() + drills.notRun(),
                "通过 " + drills.passed() + " 题，失败 " + drills.failed() + " 题，阻塞 " + drills.blocked()
                        + " 题，未执行 " + drills.notRun() + " 题。", path);
    }

    private Item count(Rule rule, long total, long met, long missed, long pending, String detail, String path) {
        var counts = new Counts(total, met, missed, pending);
        return new Item(rule.id(), rule.title(), counts.state(), Points.allocate(rule.points(), counts),
                counts, detail, base + path);
    }

    private Item exclude(Rule rule, State state, String detail, String path) {
        return new Item(rule.id(), rule.title(), state, Points.exclude(rule.points()), null, detail, base + path);
    }
}

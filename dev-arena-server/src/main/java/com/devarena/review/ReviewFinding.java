package com.devarena.review;

import java.util.ArrayList;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.acceptance.CoverageReport;
import com.devarena.review.ProjectReview.Changes;
import com.devarena.review.ProjectReview.History;
import com.devarena.review.ProjectReview.Interviews;
import com.devarena.review.ProjectReview.Requirements;
import com.devarena.review.ProjectReview.Verification;
import com.devarena.review.ProjectReviewMapper.PendingTurn;

/** 可回查的事实和核对入口。缺少用例、尚未执行、已证实失败分别说明。 */
public record ReviewFinding(String code, String message, String source) {

    static List<ReviewFinding> collect(long projectId, Interviews interviews, PendingTurn pending,
                                       Requirements requirements, Changes changes, History history,
                                       Verification verification) {
        var items = new ArrayList<ReviewFinding>();
        var base = "/api/v1/projects/" + projectId;
        if (history.acceptanceCleanupReviews() > 0) {
            items.add(new ReviewFinding("ACCEPTANCE_CLEANUP", history.acceptanceCleanupReviews()
                    + " 份验收报告曾标记清理待核对，请查阅原始回执。", base + "/acceptance/runs?cleanupStatus=REVIEW_REQUIRED"));
        }
        if (history.incidentCleanupReviews() > 0) {
            items.add(new ReviewFinding("INCIDENT_CLEANUP", history.incidentCleanupReviews()
                    + " 份演练报告曾标记清理待核对，请查阅原始回执。", base + "/incidents/runs?cleanupStatus=REVIEW_REQUIRED"));
        }
        if (interviews.turns() == 0) {
            items.add(new ReviewFinding("NO_INTERVIEWS", "还没有完整的甲方问答。", base + "/conversations"));
        } else if (pending != null) {
            items.add(new ReviewFinding("PENDING_EXTRACTION", "还有 " + interviews.pending()
                    + " 轮问答待分析，可从最早保存的一轮开始核对。",
                    ProjectEvent.messages(projectId, pending.sessionId(), pending.answerSequence())));
        }
        if (requirements.drafts() > 0) {
            items.add(new ReviewFinding("DRAFTS", requirements.drafts() + " 条草稿待审核，请对照甲方原话。",
                    base + "/requirements?status=DRAFT"));
        }
        if (requirements.confirmed() == 0) {
            items.add(new ReviewFinding("NO_CONFIRMED_REQUIREMENTS", "还没有已确认需求，无法计算需求覆盖率。",
                    base + "/requirements"));
        }
        if (changes.pending() > 0) {
            items.add(new ReviewFinding("PENDING_CHANGES", changes.pending() + " 份变更申请待决定，原确认版本仍生效。",
                    base + "/change-requests?status=PENDING"));
        }
        switch (verification.state()) {
            case SCENARIO_UNAVAILABLE -> items.add(new ReviewFinding("SCENARIO_UNAVAILABLE",
                    "原场景版本不可用，历史报告仍可从时间线回查。", base + "/review/events"));
            case NO_SUITE -> items.add(new ReviewFinding("NO_SUITE",
                    "本场景没有适用的自动验收套件，暂不评价验收与演练。", base));
            case NOT_RUN -> items.add(new ReviewFinding("NO_ACCEPTANCE",
                    "还没有验收报告，请先核对学员应用的接入状态。", base + "/integration"));
            case STALE -> items.add(new ReviewFinding("STALE_ACCEPTANCE",
                    verification.coverage().reason() == CoverageReport.Reason.RULE_CHANGED
                            ? "预约上限已变更，请按新规则重新验收并核对两个日期边界。"
                            : "最新验收与当前版本不匹配，请核对接入、场景和套件版本。",
                    base + "/acceptance/runs/" + verification.latestRunId()));
            case CURRENT -> current(items, base, verification);
        }
        var coverage = verification.coverage();
        if (coverage != null && coverage.uncovered() > 0) {
            items.add(new ReviewFinding("UNCOVERED", coverage.uncovered() + " 条已确认需求未关联用例，请核对可自动验证的范围。",
                    base + "/acceptance/coverage"));
        }
        return List.copyOf(items);
    }

    private static void current(List<ReviewFinding> items, String base, Verification verification) {
        var run = verification.acceptance();
        if (run.status() != AcceptanceReport.Status.PASSED) {
            items.add(new ReviewFinding("ACCEPTANCE_" + run.status(),
                    "最新验收有 " + run.failed() + " 项失败、" + run.blocked() + " 项阻塞、" + run.skipped()
                            + " 项跳过，请核对报告和清理结果。", base + "/acceptance/runs/" + run.runId()));
        }
        var coverage = verification.coverage();
        if (coverage.reason() == CoverageReport.Reason.NO_SNAPSHOT) {
            items.add(new ReviewFinding("NO_SNAPSHOT", "这轮验收没有需求快照，无法据此验证当前需求。", base + "/acceptance/coverage"));
        } else if (coverage.notRun() > 0) {
            items.add(new ReviewFinding("RETEST_REQUIREMENTS", coverage.notRun()
                    + " 条需求的当前版本或用例关联尚未验证。", base + "/acceptance/coverage"));
        }
        if (coverage.failed() + coverage.blocked() > 0) {
            items.add(new ReviewFinding("REQUIREMENT_CHECKS", coverage.failed() + " 条需求验证失败、"
                    + coverage.blocked() + " 条验证受阻，请核对具体用例。", base + "/acceptance/coverage"));
        }
        var drills = verification.incidents();
        if (drills.failed() + drills.blocked() + drills.notRun() > 0) {
            items.add(new ReviewFinding("INCIDENTS", "本轮演练有 " + drills.failed() + " 题失败、" + drills.blocked()
                    + " 题阻塞、" + drills.notRun() + " 题未执行，请逐题核对。", base + "/incidents/review"));
        }
    }
}

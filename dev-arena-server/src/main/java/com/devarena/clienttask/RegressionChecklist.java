package com.devarena.clienttask;

import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.clienttask.RegressionNotebook.Item;

/** 练习风险独立于甲方已确认的修复。只有同一失败证据、规则和接入下的复测才是当前结论。 */
public final class RegressionChecklist {

    private RegressionChecklist() {
    }

    public enum Risk { VERIFIED, FAILED, BLOCKED, PENDING }

    public record Summary(int total, int verified, int failed, int blocked, int pending, int stale,
                          int repeated, int cleanupReviews, String advice) {
        public boolean consistent(int issues) {
            return total == issues && verified >= 0 && failed >= 0 && blocked >= 0 && pending >= 0
                    && (long) verified + failed + blocked + pending == total && stale >= 0 && stale <= pending
                    && repeated >= 0 && repeated <= total && cleanupReviews >= 0 && cleanupReviews <= blocked + stale
                    && advice != null && !advice.isBlank();
        }
    }

    static Risk risk(boolean current, RegressionRun latest) {
        if (!current) {
            return Risk.PENDING;
        }
        return switch (latest.status()) {
            case PASSED -> Risk.VERIFIED;
            case FAILED -> Risk.FAILED;
            case RUNNING, BLOCKED -> Risk.BLOCKED;
        };
    }

    static boolean needsReview(RegressionRun run) {
        return run != null && run.status() == RegressionRun.Status.BLOCKED
                && (run.inspection() == null || run.inspection().cleanup().status() == CleanupStatus.REVIEW_REQUIRED);
    }

    static Summary summarize(List<Item> items) {
        int verified = 0, failed = 0, blocked = 0, pending = 0, stale = 0, repeated = 0, cleanup = 0;
        Item recurring = null;
        for (var item : items) {
            switch (item.risk()) {
                case VERIFIED -> verified++;
                case FAILED -> failed++;
                case BLOCKED -> blocked++;
                case PENDING -> {
                    pending++;
                    if (item.latest() != null) {
                        stale++;
                    }
                }
            }
            if (item.failures() >= 2) {
                repeated++;
                if (item.risk() == Risk.FAILED && (recurring == null || item.failures() > recurring.failures())) {
                    recurring = item;
                }
            }
            if (needsReview(item.latest())) {
                cleanup++;
            }
        }
        String advice;
        if (items.isEmpty()) {
            advice = "暂时没有甲方返工项，仍请按当前来信完成常规验收。";
        } else if (cleanup > 0) {
            advice = "先暂停试订，按原练习回执核实中断或清理存疑的预约和座位状态。";
        } else if (recurring != null) {
            advice = "「" + recurring.checkTitle() + "」在历次练习中已失败 " + recurring.failures()
                    + " 次。对照最近的失败回执和当前规则，修复后优先复测这一项。";
        } else if (failed > 0) {
            advice = "先核对失败项的预期与实际结果，修复后再验证受影响的检查项。";
        } else if (blocked > 0) {
            advice = "有练习尚无结论，请查看回执，核对执行进度、前置检查和接入条件。";
        } else if (stale > 0) {
            advice = "旧练习的规则、接入或返工证据已变化，请按当前条件重新验证。";
        } else if (pending > 0) {
            advice = "有返工项还未复测，建议交付前按当前规则验证。";
        } else if (repeated > 0) {
            advice = "当前清单已全部验证。建议把曾经反复失败的项目保留为每次交付前的检查项。";
        } else {
            advice = "当前清单已全部验证。请另行核对平台报告和甲方交付进度。";
        }
        return new Summary(items.size(), verified, failed, blocked, pending, stale, repeated, cleanup, advice);
    }
}

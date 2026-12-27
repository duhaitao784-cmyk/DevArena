package com.devarena.incident;

import static com.devarena.common.markdown.Markdown.plain;

/** 使用与 JSON 相同的复盘结果。导出不加入当前时间，便于复查相同截止点的内容。 */
final class IncidentReviewDocument {

    private IncidentReviewDocument() {
    }

    static String render(IncidentReview review) {
        var text = new StringBuilder("# 项目 ").append(review.projectId()).append(" · 故障演练复盘\n\n")
                .append("场景 ").append(plain(review.scenarioId())).append(" v").append(review.scenarioRevision());
        if (review.catalogRevision() != null) {
            text.append(" · 演练目录 v").append(review.catalogRevision());
        }
        var baseline = review.baseline();
        if (baseline != null) {
            text.append(" · 应用 ").append(plain(baseline.applicationVersion()))
                    .append(" · 接入版本 ").append(baseline.integrationVersion())
                    .append(" · 验收套件 ").append(plain(baseline.suiteVersion()))
                    .append("\n\n正常验收编号 ").append(plain(baseline.acceptanceRunId()));
        }
        if (review.asOfRunId() != null) {
            text.append("\n\n截至演练 ").append(plain(review.asOfRunId()));
        }
        text.append("\n\n## 结论\n\n**").append(label(review.status())).append("**　").append(review.summary()).append("\n");
        if (review.runCount() > 0) {
            text.append("\n本次范围包含 ").append(review.runCount()).append(" 份报告。按各题最后一次结果统计，")
                    .append(review.triggered()).append(" 题确认了故障触发。\n");
        }
        if (!review.recommendations().isEmpty()) {
            text.append("\n## 建议处理顺序\n\n");
            int i = 1;
            for (var item : review.recommendations()) {
                text.append(i++).append(". **").append(plain(item.incidentId())).append("**　").append(plain(item.advice()));
                if (item.runId() != null) {
                    text.append("（报告 ").append(plain(item.runId())).append("）");
                }
                text.append("\n");
            }
        }
        for (var item : review.incidents()) {
            text.append("\n## ").append(plain(item.incidentId())).append(" · ").append(plain(item.title()))
                    .append("\n\n**").append(label(item.status())).append("**　").append(plain(item.code())).append("\n");
            if (item.runId() == null) {
                continue;
            }
            text.append("\n共 ").append(item.runCount()).append(" 次 · 最近一次耗时 ").append(item.durationMs()).append(" 毫秒 · ")
                    .append(item.triggered() ? "已核实触发" : "未核实触发")
                    .append("\n\n开始时间 ").append(item.startedAt()).append(" · 报告 ").append(plain(item.runId())).append("\n\n");
            for (var fact : item.evidence()) {
                text.append("- ").append(plain(fact)).append("\n");
            }
            var previous = item.previous();
            if (previous != null) {
                String change = switch (previous.change()) {
                    case RECOVERED -> "由失败转为通过";
                    case REGRESSED -> "由通过转为失败";
                    case UNCHANGED -> "状态和结果代码相同";
                    case CHANGED -> "状态或结果代码有变化";
                };
                text.append("\n与上次相比，").append(change).append("。上次为 ").append(previous.status())
                        .append(" / ").append(plain(previous.code())).append("（报告 ")
                        .append(plain(previous.runId())).append("）。\n");
            }
        }
        return text.toString();
    }

    private static String label(IncidentReview.Status status) {
        return switch (status) {
            case NO_CATALOG -> "无演练目录";
            case NOT_RUN -> "未执行";
            case PARTIAL -> "证据不全";
            case PASSED -> "通过";
            case FAILED -> "失败";
            case BLOCKED -> "阻塞";
            case REVIEW_REQUIRED -> "清理待核对";
        };
    }
}

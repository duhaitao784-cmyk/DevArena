package com.devarena.review;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.Collectors;

import com.devarena.review.ProjectReportComparison.Change;
import com.devarena.review.ProjectReportComparison.Snapshot;
import com.devarena.scoring.ProjectScore.Points;
import com.devarena.scoring.ScoringRules.Metric;

import static com.devarena.common.markdown.Markdown.plain;

/** 从对比结果直接生成文档，不重新调取报告或模型。 */
final class ProjectComparisonDocument {

    private ProjectComparisonDocument() {
    }

    static String render(ProjectReportComparison comparison) {
        var text = new StringBuilder("# 项目 ").append(comparison.projectId()).append(" · 评审进步分析\n\n")
                .append("场景 ").append(plain(comparison.scenarioId())).append(" v").append(comparison.scenarioRevision())
                .append(" · 评分规则 ").append(plain(comparison.rulesVersion())).append("\n\n")
                .append("**").append(comparison.summary()).append("**\n\n")
                .append("| 报告 | 保存时间（UTC） | 评审来源 | 正式成绩或待评区间 | 已得 / 适用 | 失分 | 待评 |\n")
                .append("| --- | --- | --- | --- | ---: | ---: | ---: |\n");
        snapshot(text, "前", comparison.from());
        snapshot(text, "后", comparison.to());
        text.append('\n');
        var progress = comparison.progress();
        highlight(text, comparison, "有进步", progress.improved());
        highlight(text, comparison, "有退步", progress.regressed());
        highlight(text, comparison, "后一份有明确失分", progress.failed());
        highlight(text, comparison, "后一份仍待评", progress.pending());
        for (var note : comparison.notes()) {
            text.append("- ").append(plain(note)).append('\n');
        }

        if (comparison.from().delivery() != null || comparison.to().delivery() != null) {
            text.append("\n## 甲方交付表现\n\n仅对照两次评审时保存的记录，交付表现不计入总分。")
                    .append("首次和最终通过均按有明确业务结论的来信统计。\n\n");
            delivery(text, "前", comparison.from());
            delivery(text, "后", comparison.to());
        }

        text.append("\n## 维度分值\n\n")
                .append("分值为折算前的原始分。变化量按后一份减前一份计算。\n\n")
                .append("| 维度 | 前次已得 / 适用 | 后次已得 / 适用 | 已得变化 | 失分变化 | 待评变化 |\n")
                .append("| --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (var dimension : comparison.dimensions()) {
            var delta = dimension.delta();
            text.append("| ").append(plain(dimension.title())).append(" | ").append(earned(dimension.before()))
                    .append(" | ").append(earned(dimension.after())).append(" | ").append(signed(delta.earned()))
                    .append(" | ").append(signed(delta.lost())).append(" | ").append(signed(delta.pending())).append(" |\n");
        }
        text.append("\n## 指标变化与依据\n\n")
                .append("| 指标 | 变化 | 前次依据 | 后次依据 |\n")
                .append("| --- | --- | --- | --- |\n");
        for (var dimension : comparison.dimensions()) {
            for (var item : dimension.items()) {
                text.append("| ").append(plain(item.title())).append(" | ").append(label(item.change()))
                        .append(" | ").append(plain(item.before().detail())).append(" | ")
                        .append(plain(item.after().detail())).append(" |\n");
            }
        }
        text.append("\n## 后一份报告的练习建议\n\n");
        for (var step : comparison.nextSteps()) {
            text.append(step.priority()).append(". **").append(plain(step.goal())).append("**　")
                    .append(plain(step.action())).append("\n   - **如何验证**　").append(plain(step.verify())).append('\n');
        }
        text.append("\n## 原始报告\n\n")
                .append("- 前一份　").append(plain(comparison.from().source())).append('\n')
                .append("- 后一份　").append(plain(comparison.to().source())).append('\n');
        return text.toString();
    }

    private static void delivery(StringBuilder text, String label, Snapshot snapshot) {
        text.append("### ").append(label).append("一份\n\n");
        var advice = snapshot.delivery();
        if (advice == null) {
            text.append("这份评审未保存交付快照。\n\n");
            return;
        }
        var t = advice.performance().totals();
        text.append("收到 ").append(t.received()).append(" 封来信，已交付 ").append(t.delivered())
                .append(" 封，其中旧版凭证 ").append(t.legacy()).append(" 封。专项试订 ").append(t.attempts())
                .append(" 次，返工 ").append(t.rework()).append(" 次，待核实 ").append(t.blocked())
                .append(" 次，验收中 ").append(t.reviewing()).append(" 次。\n\n");
        if (t.evaluated() > 0) {
            text.append("首次通过 ").append(t.firstPassed()).append(" / ").append(t.evaluated())
                    .append("，最终通过 ").append(t.delivered() - t.legacy()).append(" / ").append(t.evaluated());
            if (t.issues() > 0) {
                text.append("，问题已解决 ").append(t.resolved()).append(" / ").append(t.issues());
            }
            text.append("。\n\n");
        }
        text.append("- ").append(plain(advice.evidence())).append("\n- **").append(plain(advice.goal()))
                .append("**　").append(plain(advice.action())).append("\n- ").append(plain(advice.verify()))
                .append("\n- ").append(plain(advice.question())).append('\n');
        var practice = advice.practice();
        if (practice != null) {
            var issue = advice.performance().tasks().stream().filter(task -> task.taskId() == practice.taskId())
                    .flatMap(task -> task.issues().stream()).filter(i -> i.check().equals(practice.check()))
                    .findFirst().orElseThrow();
            String state = switch (practice.state()) {
                case PENDING -> "待修复";
                case FIXED -> "已修复";
                case REGRESSED -> "再次失败";
                case VERIFIED -> "已验证";
            };
            text.append("- **回归练习**　").append(plain(issue.title())).append(" · ").append(state)
                    .append("\n- ").append(plain(practice.action())).append("\n- ").append(plain(practice.verify())).append('\n');
        }
        var regression = advice.regression();
        if (regression != null) {
            text.append("- **回归清单**　共 ").append(regression.total()).append(" 项，已验证 ").append(regression.verified())
                    .append(" 项，失败 ").append(regression.failed()).append(" 项，阻塞 ").append(regression.blocked())
                    .append(" 项，待验证 ").append(regression.pending()).append(" 项\n- 旧结论 ").append(regression.stale())
                    .append(" 项，反复失败 ").append(regression.repeated()).append(" 项，清理待核实 ")
                    .append(regression.cleanupReviews()).append(" 项\n- ").append(plain(regression.advice())).append('\n');
        }
        text.append('\n');
    }

    private static void highlight(StringBuilder text, ProjectReportComparison comparison, String title, List<Metric> ids) {
        if (!ids.isEmpty()) {
            var names = comparison.dimensions().stream().flatMap(d -> d.items().stream())
                    .filter(item -> ids.contains(item.id())).map(item -> plain(item.title())).collect(Collectors.joining("、"));
            text.append("- **").append(title).append("**　").append(names).append('\n');
        }
    }

    private static void snapshot(StringBuilder text, String label, Snapshot snapshot) {
        var range = snapshot.range();
        String result = range == null ? snapshot.score() + " 分" : range.minimum() + " 至 " + range.maximum() + " 分";
        text.append("| ").append(label).append(" | ").append(snapshot.createdAt()).append(" | ")
                .append(plain(snapshot.provider())).append(" | ").append(result).append(" | ")
                .append(earned(snapshot.points())).append(" | ").append(number(snapshot.points().lost()))
                .append(" | ").append(number(snapshot.points().pending())).append(" |\n");
    }

    private static String earned(Points points) {
        return points.applicable() == 0 ? "不适用" : number(points.earned()) + " / " + points.applicable();
    }

    private static String signed(BigDecimal value) {
        return (value.signum() > 0 ? "+" : "") + number(value);
    }

    private static String number(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String label(Change change) {
        return switch (change) {
            case IMPROVED -> "有进步";
            case REGRESSED -> "有退步";
            case NEW_LOSS -> "新增失分";
            case MORE_PENDING -> "待评分值增加";
            case MIXED -> "得分与失分均增加";
            case SCOPE_CHANGED -> "适用范围变化";
            case EVIDENCE_CHANGED -> "依据变化";
            case UNCHANGED -> "无变化";
        };
    }
}

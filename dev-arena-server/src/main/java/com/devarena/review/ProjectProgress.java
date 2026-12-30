package com.devarena.review;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

import com.devarena.common.exception.ApiException;
import com.devarena.review.ProjectReportComparison.Basis;
import com.devarena.review.ProjectReportComparison.Change;
import com.devarena.review.ProjectReportComparison.Delta;
import com.devarena.review.ProjectReportComparison.Dimension;
import com.devarena.review.ProjectReportComparison.Evidence;
import com.devarena.review.ProjectReportComparison.MetricChange;
import com.devarena.review.ProjectReportComparison.Progress;
import com.devarena.review.ProjectReportComparison.Snapshot;
import com.devarena.scoring.ProjectScore;
import com.devarena.scoring.ProjectScore.Item;
import com.devarena.scoring.ProjectScore.Points;
import com.devarena.scoring.ProjectScore.State;
import com.devarena.scoring.ProjectScore.Status;
import com.devarena.scoring.ScoringRules.Area;
import com.devarena.scoring.ScoringRules.Metric;
import org.springframework.http.HttpStatus;

/** 只解释两个存档中的分值与计数。评语措辞、调用模式和报告时间都不参与判定。 */
final class ProjectProgress {

    private ProjectProgress() {
    }

    static ProjectReportComparison compare(ProjectReport first, ProjectReport last) {
        var before = first.feedback().assessment();
        var after = last.feedback().assessment();
        var previous = Index.of(before);
        var current = Index.of(after);
        if (before.projectId() != after.projectId() || !before.scenarioId().equals(after.scenarioId())
                || before.scenarioRevision() != after.scenarioRevision() || !before.rulesVersion().equals(after.rulesVersion())
                || !previous.owners().equals(current.owners()) || differentCriteria(before.verification(), after.verification())) {
            throw incompatible();
        }

        var dimensions = new ArrayList<Dimension>();
        for (var area : after.dimensions()) {
            var old = previous.areas().get(area.id());
            var items = area.items().stream().map(item -> compare(previous.items().get(item.id()), item)).toList();
            dimensions.add(new Dimension(area.id(), area.title(), old.points(), area.points(),
                    Delta.between(old.points(), area.points()), items));
        }
        var items = dimensions.stream().flatMap(d -> d.items().stream()).toList();
        var from = Snapshot.of(first);
        var to = Snapshot.of(last);
        var basis = basis(from, to, items);
        var scoreDelta = basis == Basis.FINAL_SCORES ? to.score().subtract(from.score()) : null;
        boolean ranges = basis == Basis.PARTIAL_RANGES;
        return new ProjectReportComparison(after.projectId(), after.scenarioId(), after.scenarioRevision(),
                after.rulesVersion(), from, to, basis, scoreDelta,
                ranges ? to.range().minimum().subtract(from.range().minimum()) : null,
                ranges ? to.range().maximum().subtract(from.range().maximum()) : null,
                Delta.between(from.points(), to.points()), summary(basis, from, to, scoreDelta),
                notes(from, to, items), progress(items), List.copyOf(dimensions), last.feedback().nextSteps());
    }

    private static boolean differentCriteria(ProjectReview.Verification before, ProjectReview.Verification after) {
        var a = before.acceptance();
        var b = after.acceptance();
        if (a != null && b != null && (!a.suiteVersion().equals(b.suiteVersion()) || a.differentWindow(b))) {
            return true;
        }
        var first = before.incidents().catalogRevision();
        var last = after.incidents().catalogRevision();
        return first != null && last != null && !first.equals(last);
    }

    private static MetricChange compare(Item before, Item after) {
        if (before.points().weight() != after.points().weight()) {
            throw incompatible();
        }
        var delta = Delta.between(before.points(), after.points());
        return new MetricChange(after.id(), after.title(), change(before, after, delta),
                Evidence.of(before), Evidence.of(after), delta);
    }

    private static Change change(Item before, Item after, Delta delta) {
        if (delta.applicable() != 0) {
            return Change.SCOPE_CHANGED;
        }
        if (after.state() == State.NOT_APPLICABLE) {
            return Change.UNCHANGED;
        }
        var a = before.counts();
        var b = after.counts();
        int gain = delta.earned().signum();
        int loss = delta.lost().signum();
        // 新增待测项会稀释原有得分。已得减少只有伴随明确失分和达标数下降，才标记为退步。
        if (gain > 0 && loss > 0) {
            return Change.MIXED;
        }
        if (loss > 0 && b.missed() > a.missed()) {
            return gain < 0 && b.met() < a.met() ? Change.REGRESSED : Change.NEW_LOSS;
        }
        // 仅因移除样本而提高得分，或失败转为待测，都不能推断为修复。
        if (gain > 0 && b.met() > a.met() && b.missed() <= a.missed()) {
            return Change.IMPROVED;
        }
        if (delta.pending().signum() > 0) {
            return Change.MORE_PENDING;
        }
        if (!a.equals(b) || !before.detail().equals(after.detail()) || before.state() != after.state()) {
            return Change.EVIDENCE_CHANGED;
        }
        return Change.UNCHANGED;
    }

    private static Progress progress(List<MetricChange> items) {
        return new Progress(select(items, item -> item.change() == Change.IMPROVED),
                select(items, item -> item.change() == Change.REGRESSED),
                select(items, item -> item.after().counts() != null && item.after().counts().missed() > 0),
                select(items, item -> item.after().state() == State.WAITING || item.after().state() == State.PARTIAL));
    }

    private static List<Metric> select(List<MetricChange> items, Predicate<MetricChange> filter) {
        return items.stream().filter(filter).map(MetricChange::id).toList();
    }

    private static Basis basis(Snapshot from, Snapshot to, List<MetricChange> items) {
        if (items.stream().anyMatch(item -> item.change() == Change.SCOPE_CHANGED)) {
            return Basis.SCOPE_CHANGED;
        }
        if (from.status() == Status.SCORED) {
            return to.status() == Status.SCORED ? Basis.FINAL_SCORES : Basis.NOW_PARTIAL;
        }
        return to.status() == Status.SCORED ? Basis.NOW_SCORED : Basis.PARTIAL_RANGES;
    }

    private static String summary(Basis basis, Snapshot from, Snapshot to, BigDecimal scoreDelta) {
        return switch (basis) {
            case FINAL_SCORES -> switch (scoreDelta.signum()) {
                case 0 -> "两次正式成绩均为 " + to.score() + " 分。";
                case 1 -> "正式成绩从 " + from.score() + " 分提高到 " + to.score() + " 分，增加 " + scoreDelta + " 分。";
                default -> "正式成绩从 " + from.score() + " 分降至 " + to.score() + " 分，减少 " + scoreDelta.abs() + " 分。";
            };
            case PARTIAL_RANGES -> "两次均有待评项。分数下限" + bound(from.range().minimum(), to.range().minimum())
                    + "，上限" + bound(from.range().maximum(), to.range().maximum()) + "。";
            case NOW_SCORED -> "前一份仍有待评项，后一份已得到正式成绩 " + to.score() + " 分。";
            case NOW_PARTIAL -> "前一份正式成绩为 " + from.score() + " 分。后一份有待评项，暂不计算总分差。";
            case SCOPE_CHANGED -> "适用分值从 " + from.points().applicable() + " 分变为 " + to.points().applicable()
                    + " 分。计分范围发生变化，请按指标核对进展。";
        };
    }

    private static String bound(BigDecimal from, BigDecimal to) {
        return from.compareTo(to) == 0 ? "仍为 " + to : "从 " + from + " 变为 " + to;
    }

    private static List<String> notes(Snapshot from, Snapshot to, List<MetricChange> items) {
        var notes = new ArrayList<String>();
        var before = from.verification().incidents().acceptanceRunId();
        var after = to.verification().incidents().acceptanceRunId();
        if (before != null && !Objects.equals(before, after)) {
            notes.add("演练基线已变化。旧基线下的通过记录不会自动沿用，请核对后一份报告的验收和演练编号。");
        }
        var oldCoverage = from.verification().coverage();
        var coverage = to.verification().coverage();
        if (oldCoverage != null && coverage != null && coverage.covered() > oldCoverage.covered() && coverage.notRun() > 0) {
            notes.add("已关联用例的需求从 " + oldCoverage.covered() + " 条增加到 " + coverage.covered()
                    + " 条，仍有 " + coverage.notRun() + " 条未验证。请执行验收并核对当前需求版本。");
        }
        if (items.stream().anyMatch(item -> item.before().counts() != null && item.after().counts() != null
                && item.before().counts().total() != item.after().counts().total())) {
            notes.add("部分指标的统计数量发生变化。请对照两次的达标、未达标和待评数量查看分值变化。");
        }
        return List.copyOf(notes);
    }

    /** 依照快照中的编号对齐，允许维度及指标重新排序，不拿当前的规则文件覆盖历史权重。 */
    private record Index(Map<Area, ProjectScore.Dimension> areas, Map<Metric, Item> items, Map<Metric, Area> owners) {
        static Index of(ProjectScore score) {
            if (score.scenarioId() == null || score.rulesVersion() == null || !valid(score.points()) || !hasGrade(score)
                    || score.verification() == null || score.verification().incidents() == null
                    || (score.verification().acceptance() != null && score.verification().acceptance().suiteVersion() == null)) {
                throw ProjectReportHistory.unreadable();
            }
            var areas = new EnumMap<Area, ProjectScore.Dimension>(Area.class);
            var items = new EnumMap<Metric, Item>(Metric.class);
            var owners = new EnumMap<Metric, Area>(Metric.class);
            for (var area : score.dimensions()) {
                if (area == null || area.id() == null || area.title() == null || !valid(area.points())
                        || area.items() == null || area.items().isEmpty() || areas.put(area.id(), area) != null) {
                    throw ProjectReportHistory.unreadable();
                }
                for (var item : area.items()) {
                    if (!valid(item) || items.put(item.id(), item) != null) {
                        throw ProjectReportHistory.unreadable();
                    }
                    owners.put(item.id(), area.id());
                }
            }
            if (areas.size() != Area.values().length || items.size() != Metric.values().length) {
                throw ProjectReportHistory.unreadable();
            }
            return new Index(areas, items, owners);
        }

        private static boolean hasGrade(ProjectScore score) {
            var range = score.range();
            if (score.status() == Status.SCORED) {
                return score.score() != null && range == null;
            }
            return score.status() == Status.PARTIAL && score.score() == null && range != null
                    && range.minimum() != null && range.maximum() != null;
        }

        private static boolean valid(Item item) {
            if (item == null || item.id() == null || item.title() == null || !valid(item.points())
                    || item.detail() == null || item.source() == null || item.state() == null) {
                return false;
            }
            if (item.state() == State.NOT_APPLICABLE) {
                return item.counts() == null && item.points().applicable() == 0;
            }
            return item.state() != State.UNAVAILABLE && item.counts() != null && item.points().excluded() == 0;
        }

        private static boolean valid(Points points) {
            return points != null && points.weight() > 0 && points.weight() <= 100 && points.excluded() >= 0
                    && points.earned() != null && points.earned().signum() >= 0
                    && points.lost() != null && points.lost().signum() >= 0
                    && points.pending() != null && points.pending().signum() >= 0
                    && points.earned().add(points.lost()).add(points.pending())
                    .compareTo(BigDecimal.valueOf(points.applicable())) == 0;
        }
    }

    private static ApiException incompatible() {
        return new ApiException(HttpStatus.CONFLICT, "PROJECT_REPORTS_INCOMPATIBLE",
                "两份报告的场景、评分规则、验收套件、预约规则或演练目录不一致，请分别查看原报告");
    }
}

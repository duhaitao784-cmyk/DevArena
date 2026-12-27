package com.devarena.scoring;

import java.io.IOException;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.review.ProjectReview;
import com.devarena.scoring.ProjectScore.Dimension;
import com.devarena.scoring.ProjectScore.Item;
import com.devarena.scoring.ProjectScore.Points;
import com.devarena.scoring.ProjectScore.Range;
import com.devarena.scoring.ProjectScore.State;
import com.devarena.scoring.ProjectScore.Status;
import org.springframework.stereotype.Component;

/** 仅依赖一份已提交的项目复盘和一版规则。相同输入得到相同的分项与总分。 */
@Component
public class ProjectScoreEngine {

    private final ScoringRules rules;

    public ProjectScoreEngine() throws IOException {
        this.rules = ScoringRules.load();
    }

    public ScoringRules rules() {
        return rules;
    }

    public ProjectScore evaluate(ProjectReview review) {
        var evidence = new ScoreEvidence(review);
        var dimensions = rules.dimensions().stream().map(area -> {
            var items = area.rules().stream().map(evidence::evaluate).toList();
            var points = items.stream().map(Item::points).reduce(Points::plus).orElseThrow();
            return new Dimension(area.id(), area.title(), points, items);
        }).toList();
        var totals = dimensions.stream().map(Dimension::points).reduce(Points::plus).orElseThrow();
        var items = dimensions.stream().flatMap(area -> area.items().stream()).toList();
        var status = status(review, items);
        var score = status == Status.SCORED ? totals.percentage(totals.earned()) : null;
        var range = status == Status.PARTIAL ? new Range(totals.percentage(totals.earned()),
                totals.percentage(totals.earned().add(totals.pending()))) : null;
        var project = review.project();
        return new ProjectScore(project.id(), project.scenarioId(), project.scenarioRevision(), rules.version(),
                status, score, range, totals, review.verification(), dimensions, review.findings());
    }

    private static Status status(ProjectReview review, List<Item> items) {
        var current = review.verification();
        if ((current.acceptance() != null && current.acceptance().cleanupStatus() == CleanupStatus.REVIEW_REQUIRED)
                || (current.incidents() != null && current.incidents().cleanupReviewCount() > 0)) {
            return Status.REVIEW_REQUIRED;
        }
        if (items.stream().anyMatch(item -> item.state() == State.UNAVAILABLE)) {
            return Status.UNSUPPORTED;
        }
        if (review.interviews().turns() == 0 && review.requirements().total() == 0
                && review.changes().total() == 0 && review.history().acceptanceRuns() == 0) {
            return Status.NO_EVIDENCE;
        }
        // 按原始计数判断是否仍有待评项，不能因为待评分值四舍五入到了 0 就公布总分。
        if (items.stream().anyMatch(item -> item.state() == State.WAITING || item.state() == State.PARTIAL)) {
            return Status.PARTIAL;
        }
        return Status.SCORED;
    }
}

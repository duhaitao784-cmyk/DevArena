package com.devarena.clienttask;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.devarena.acceptance.AcceptanceReport.Check;
import com.devarena.acceptance.AcceptanceReport.Cleanup;
import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Slot;
import com.devarena.acceptance.AcceptanceReport.Status;
import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.DeliveryInspection.Step;
import com.devarena.common.exception.ApiException;
import com.devarena.requirement.entity.RequirementChangeRequest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryReviewTest {

    @Test
    void countsLettersRatherThanAttemptsAndKeepsFailuresSeparateAcrossLetters() {
        var review = DeliveryReview.summarize(1, List.of(
                task(trial(3, 1, null, null)),
                task(trial(2, 1, Step.LAST_CREATE, null), trial(2, 2, null, "PASSED")),
                task(trial(1, 1, Step.LAST_CREATE, null), trial(1, 2, null, null))));
        var totals = review.totals();
        assertThat(totals.evaluated()).isEqualTo(3);
        assertThat(totals.attempts()).isEqualTo(5);
        assertThat(totals.rework()).isEqualTo(2);
        assertThat(totals.issues()).isEqualTo(2);
        assertThat(totals.resolved()).isEqualTo(2);
        assertThat(totals.samplesPassed()).isOne();
        assertThat(totals.firstPassRate()).isEqualByComparingTo("33.33");
        assertThat(totals.acceptanceRate()).isEqualByComparingTo("100");
        assertThat(review.consistent(1, 2)).isTrue();
        assertThat(review.consistent(2, 2)).isFalse();
        assertThat(review.consistent(1, 4)).isFalse();
        assertThat(new DeliveryReview(1, totals, List.of(review.tasks().getFirst())).consistent(1, 3)).isFalse();
    }

    @Test
    void repeatsReopenAnIssueAndSkippedChecksDoNotResolveIt() {
        var one = trial(1, 1, Step.LAST_CREATE, null);
        var two = trial(1, 2, Step.LAST_CREATE, null);
        var three = trial(1, 3, Step.LAST_QUERY, null);
        var four = trial(1, 4, Step.LAST_REPLAY, null);
        var five = trial(1, 5, Step.LAST_CREATE, null);
        var skipped = task(one, two, three);
        assertThat(skipped.issues()).hasSize(2);
        assertThat(skipped.issues().getFirst().failed().attempt()).isEqualTo(2);
        assertThat(skipped.issues().getFirst().fixed()).isNull();
        assertThat(task(one, two, three, four).issues().getFirst().fixed().attempt()).isEqualTo(4);
        var reopened = task(one, two, three, four, five);
        assertThat(reopened.issues()).hasSize(3);
        assertThat(reopened.issues().getFirst().failed().attempt()).isEqualTo(5);
        assertThat(reopened.issues().getFirst().fixed()).isNull();
        assertThat(reopened.issues().getLast().fixed()).isNull();
        var fixed = task(one, two, three, four, five, trial(1, 6, null, null));
        assertThat(fixed.issues().getFirst().fixed().attempt()).isEqualTo(6);
        assertThat(fixed.issues().get(1).fixed().attempt()).isEqualTo(4);
    }

    @Test
    void blockedResultsAndMissingOldOrdersCannotStandInForBusinessEvidence() {
        var initial = trial(1, 1, null, "FAILED");
        var blocked = trial(1, 2, null, "PASSED").blocked(DeliveryFeedback.stale());
        var passed = trial(1, 3, null, null);
        var result = task(initial, blocked, passed);
        assertThat(result.blocked()).isOne();
        assertThat(result.issues()).singleElement().satisfies(issue -> {
            assertThat(issue.check()).isEqualTo("OLD_ORDER");
            assertThat(issue.fixed()).isNull();
        });
        assertThat(task(initial, blocked, trial(1, 3, null, "PASSED")).issues().getFirst().fixed().attempt())
                .isEqualTo(3);
        var interrupted = trial(1, 1, null, null).blocked(DeliveryFeedback.stale());
        var totals = DeliveryReview.count(List.of(task(interrupted)));
        assertThat(totals.firstPassRate()).isNull();
        assertThat(totals.acceptanceRate()).isNull();
        assertThat(DeliveryReview.count(List.of(task(interrupted, trial(1, 2, null, null)))).firstPassed()).isOne();
    }

    @Test
    void rejectsGapsMixedTasksAndTrialsAfterAcceptance() {
        var failed = trial(1, 1, Step.OUTSIDE_QUERY, null);
        assertThatThrownBy(() -> task(failed, trial(1, 3, null, null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> task(failed, trial(2, 2, null, null))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> task(trial(1, 1, null, null), trial(1, 2, null, null))).isInstanceOf(ApiException.class);
    }

    private static DeliveryReview.Task task(DeliveryReceipt... trials) {
        var last = trials[trials.length - 1];
        var passed = last.status() == DeliveryReceipt.Status.PASSED;
        var task = new ClientTask(last.taskId(), 1, "HOLIDAY", "寒假", "来信", 0, 7, 10,
                "base", Instant.EPOCH, null, true, 23L, RequirementChangeRequest.Status.APPROVED, 5L,
                passed ? Stage.DELIVERED : Stage.valueOf(last.status().name()),
                passed ? last.runId() : null, passed ? last.completedAt() : null, last);
        var tally = new DeliveryReview.Tally(task);
        Arrays.stream(trials).forEach(tally::add);
        return tally.result();
    }

    private static DeliveryReceipt trial(long id, int attempt, Step failure, String sample) {
        var receipt = new DeliveryReceipt(1, id, attempt, "run-" + id + "-" + attempt, 23, 1, "v", 7, 10,
                new Slot("2027-01-11", "17:00", "18:00"), new Slot("2027-01-12", "17:00", "18:00"),
                Instant.EPOCH, null, DeliveryReceipt.Status.REVIEWING, null, null);
        var checks = new ArrayList<Check>();
        for (var step : Step.values()) {
            var status = step == failure ? Status.FAILED
                    : failure != null && step.ordinal() > failure.ordinal() ? Status.SKIPPED : Status.PASSED;
            checks.add(new Check(step.name(), step.title, step.slot(receipt), step.expected, status, "CODE", "结果", 1));
        }
        var inspection = new DeliveryReceipt.Inspection(checks,
                new Cleanup(CleanupStatus.VERIFIED, 1, "AVAILABLE", List.of()), sample);
        var end = receipt.finish(inspection, DeliveryFeedback.local(7, 10, inspection));
        assertThat(end.consistent()).isTrue();
        return end;
    }
}

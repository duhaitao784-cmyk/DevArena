package com.devarena.clienttask;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.devarena.acceptance.AcceptanceReport;
import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.DeliveryReceipt.Status;

/** 按来信统计交付表现。摘要只保留可回查的编号，不复制甲方原文、试订内容或模型评语。 */
public record DeliveryReview(long projectId, Totals totals, List<Task> tasks) {

    public DeliveryReview {
        tasks = List.copyOf(tasks);
    }

    public record Totals(int received, int delivered, int legacy, int superseded,
                         int attempts, int rework, int blocked, int reviewing, int cleanupReviews,
                         int evaluated, int firstPassed, BigDecimal firstPassRate, BigDecimal acceptanceRate,
                         int issues, int resolved, int samplesPassed) {
    }

    public record Task(long taskId, String title, int fromDays, int toDays, Stage stage, Long requestId,
                       String baselineRunId, String deliveryRunId, int attempts, int rework, int blocked,
                       int cleanupReviews, String lastRunId, Status lastStatus, Blocker blocker,
                       String existingOrder, List<Issue> issues) {
        public Task {
            issues = List.copyOf(issues);
        }
    }

    public enum Blocker { CLEANUP, INTERRUPTED, STALE, NO_SEAT, UNAVAILABLE }

    public record Evidence(int attempt, String runId) {
    }

    /** 同一封来信中同一项反复失败算一个问题。再次退化时重新打开，保留最近一次失败。 */
    public record Issue(String check, String title, Evidence failed, Evidence fixed) {
    }

    static DeliveryReview from(long projectId, List<ClientTask> tasks, DeliveryHistory history) {
        var results = tasks.stream().map(task -> {
            var tally = new Tally(task);
            history.replay(task, tally::add);
            return tally.result();
        }).toList();
        return summarize(projectId, results);
    }

    public static DeliveryReview summarize(long projectId, List<Task> tasks) {
        return new DeliveryReview(projectId, count(tasks), tasks);
    }

    /** 历史快照自行核对，不读取当前来信，也不套用今天的业务反馈。 */
    public boolean consistent(long project, long focus) {
        return projectId == project && tasks.stream().anyMatch(t -> t.taskId() == focus)
                && tasks.stream().allMatch(t -> t.stage() != null && t.title() != null
                        && t.issues().stream().allMatch(i -> i.check() != null && i.title() != null && i.failed() != null))
                && count(tasks).equals(totals);
    }

    static Totals count(List<Task> tasks) {
        int delivered = 0, legacy = 0, superseded = 0, attempts = 0, rework = 0, blocked = 0, reviewing = 0;
        int cleanup = 0, evaluated = 0, first = 0, issues = 0, resolved = 0, samples = 0;
        for (var task : tasks) {
            if (task.stage() == Stage.DELIVERED) {
                delivered++;
                if (task.lastStatus() == null) {
                    legacy++;
                } else {
                    if (task.rework() == 0) {
                        first++;
                    }
                    if ("PASSED".equals(task.existingOrder())) {
                        samples++;
                    }
                }
            }
            if (task.stage() == Stage.SUPERSEDED) {
                superseded++;
            }
            if (task.rework() > 0 || task.lastStatus() == Status.PASSED) {
                evaluated++;
            }
            if (task.lastStatus() == Status.REVIEWING) {
                reviewing++;
            }
            attempts += task.attempts();
            rework += task.rework();
            blocked += task.blocked();
            cleanup += task.cleanupReviews();
            issues += task.issues().size();
            resolved += (int) task.issues().stream().filter(i -> i.fixed() != null).count();
        }
        return new Totals(tasks.size(), delivered, legacy, superseded, attempts, rework, blocked, reviewing,
                cleanup, evaluated, first, rate(first, evaluated), rate(delivered - legacy, evaluated),
                issues, resolved, samples);
    }

    private static BigDecimal rate(int passed, int evaluated) {
        return evaluated == 0 ? null : BigDecimal.valueOf(100L * passed)
                .divide(BigDecimal.valueOf(evaluated), 2, RoundingMode.HALF_UP);
    }

    static final class Tally {
        private final ClientTask task;
        private final Map<String, Issue> issues = new LinkedHashMap<>();
        private int attempts;
        private int rework;
        private int blocked;
        private int cleanup;

        Tally(ClientTask task) {
            this.task = task;
        }

        void add(DeliveryReceipt receipt) {
            var status = receipt.status();
            if (receipt.projectId() != task.projectId() || receipt.taskId() != task.id()
                    || !Objects.equals(task.requestId(), receipt.requestId())
                    || receipt.fromDays() != task.fromDays() || receipt.toDays() != task.toDays()
                    || receipt.attempt() != attempts + 1 || receipt.runId().equals(task.baselineRunId())
                    || task.lastDelivery() == null || (status == Status.PASSED || status == Status.REVIEWING)
                    && receipt.attempt() != task.lastDelivery().attempt()) {
                throw DeliveryHistory.invalid();
            }
            attempts++;
            if (status == Status.REVIEWING) {
                return;
            }
            var inspection = receipt.inspection();
            if (status == Status.BLOCKED) {
                blocked++;
                if (needsCleanup(inspection)) {
                    cleanup++;
                }
                return;
            }
            if (status == Status.REWORK) {
                rework++;
            }
            var evidence = new Evidence(receipt.attempt(), receipt.runId());
            for (var check : inspection.checks()) {
                observe(check.id(), DeliveryInspection.Step.valueOf(check.id()).title, check.status().name(), evidence);
            }
            observe("OLD_ORDER", "旧单回查与重放", inspection.existingOrder(), evidence);
        }

        private void observe(String check, String title, String result, Evidence evidence) {
            var prior = issues.get(check);
            if ("FAILED".equals(result)) {
                issues.put(check, new Issue(check, title, evidence, null));
            } else if ("PASSED".equals(result) && prior != null && prior.fixed() == null) {
                issues.put(check, new Issue(check, title, prior.failed(), evidence));
            }
        }

        Task result() {
            var last = task.lastDelivery();
            var status = last == null ? null : last.status();
            if (last != null && (attempts != last.attempt()
                    || (status == Status.PASSED) != (task.stage() == Stage.DELIVERED)
                    || status == Status.PASSED && !last.runId().equals(task.deliveryRunId()))) {
                throw DeliveryHistory.invalid();
            }
            return new Task(task.id(), task.title(), task.fromDays(), task.toDays(), task.stage(), task.requestId(),
                    task.baselineRunId(), task.deliveryRunId(), attempts, rework, blocked, cleanup,
                    last == null ? null : last.runId(), status, status == Status.BLOCKED ? blocker(last) : null,
                    last == null || last.inspection() == null ? null : last.inspection().existingOrder(),
                    List.copyOf(issues.values()));
        }

        private static boolean needsCleanup(DeliveryReceipt.Inspection inspection) {
            return inspection != null && inspection.cleanup().status() == AcceptanceReport.CleanupStatus.REVIEW_REQUIRED;
        }

        private static Blocker blocker(DeliveryReceipt last) {
            if (needsCleanup(last.inspection())) {
                return Blocker.CLEANUP;
            }
            return switch (last.feedback().focus()) {
                case "INTERRUPTED" -> Blocker.INTERRUPTED;
                case "NO_SEAT" -> Blocker.NO_SEAT;
                case "STALE" -> Blocker.STALE;
                default -> Blocker.UNAVAILABLE;
            };
        }
    }
}

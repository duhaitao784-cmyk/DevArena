package com.devarena.clienttask;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

import com.devarena.acceptance.BookingWindowRules.Rule;
import com.devarena.clienttask.DeliveryReview.Evidence;
import com.devarena.clienttask.DeliveryReview.Issue;
import com.devarena.clienttask.DeliveryReview.Task;

/** 错题归属于来信和检查项。历史交付证据保持原样，练习始终按当前项目约定出题。 */
public record RegressionNotebook(long projectId, Integer maxDaysAhead, Long ruleChangeId, int integrationVersion,
                                 String applicationVersion, String unavailable, List<Item> items,
                                 RegressionChecklist.Summary summary, String activeBatchId) {

    public enum State { REGRESSED, PENDING, FIXED, VERIFIED }

    public record Item(long taskId, String title, int fromDays, int toDays, String check, String checkTitle,
                       State state, Evidence failed, Evidence fixed, String action, String verify,
                       int attempts, RegressionRun latest, int failures, RegressionChecklist.Risk risk) {
    }

    /** 评审只冻结一道练习，不附带试订、应用版本或清理明细。 */
    public record Practice(long taskId, String check, State state, String action, String verify) {
        public boolean consistent(DeliveryReview review) {
            return state != null && action != null && verify != null && review.tasks().stream()
                    .filter(t -> t.taskId() == taskId).flatMap(t -> t.issues().stream())
                    .anyMatch(i -> i.check().equals(check) && (state != State.PENDING || i.fixed() == null)
                            && (state != State.FIXED || i.fixed() != null));
        }
    }

    public Practice recommendation() {
        return items.isEmpty() ? null : practice(items.getFirst());
    }

    private static Practice practice(Item item) {
        return new Practice(item.taskId(), item.check(), item.state(), item.action(), item.verify());
    }

    public static RegressionNotebook from(DeliveryReview review, Rule rule, int version, String application,
                                           String unavailable, BiFunction<Long, String, RegressionRun> latest) {
        return from(review, rule, version, application, unavailable, latest, Map.of(), null);
    }

    record Key(long taskId, String check) {
    }

    static RegressionNotebook from(DeliveryReview review, Rule rule, int version, String application,
                                   String unavailable, BiFunction<Long, String, RegressionRun> latest,
                                   Map<Key, Integer> failures, String activeBatchId) {
        var items = review.tasks().stream().flatMap(task -> task.issues().stream()
                .map(issue -> item(task, issue, rule, version, application, latest.apply(task.taskId(), issue.check()),
                        failures.getOrDefault(new Key(task.taskId(), issue.check()), 0))))
                .sorted(Comparator.comparing(Item::state)).toList();
        return new RegressionNotebook(review.projectId(), rule == null ? null : rule.maxDaysAhead(),
                rule == null ? null : rule.ruleChangeId(), version, application, unavailable, items,
                RegressionChecklist.summarize(items), activeBatchId);
    }

    private static Item item(Task task, Issue issue, Rule rule, int version, String application, RegressionRun latest,
                             int failures) {
        State state = issue.fixed() == null ? State.PENDING : State.FIXED;
        boolean current = rule != null && latest != null && latest.failedAttempt() == issue.failed().attempt()
                && latest.ruleChangeId() == rule.ruleChangeId() && latest.maxDaysAhead() == rule.maxDaysAhead()
                && latest.integrationVersion() == version && Objects.equals(latest.applicationVersion(), application);
        if (current && latest.status() == RegressionRun.Status.PASSED) {
            state = State.VERIFIED;
        } else if (current && latest.status() == RegressionRun.Status.FAILED) {
            state = State.REGRESSED;
        }
        String action = rule == null ? "场景版本不可用，请先恢复项目场景再复测。" : action(issue.check(), rule.maxDaysAhead());
        String verify = switch (state) {
            case PENDING -> "修改后执行专项复测，核对目标项通过且没有遗留试订。";
            case FIXED -> "交付中已修复。用当前规则再测一次，核对修复仍然有效。";
            case REGRESSED -> "对照上次复测的实际结果修复，再验证目标项和清理结果。";
            case VERIFIED -> issue.fixed() == null ? "专项已通过。仍需按当前来信完成平台验收和正式交付。"
                    : "专项已通过。把这一项保留为修改后的回归测试。";
        };
        if (current && latest.status() == RegressionRun.Status.BLOCKED) {
            verify = "上次练习待核实。请先打开练习回执，核对中断原因和清理结果。";
        } else if (current && latest.status() == RegressionRun.Status.RUNNING) {
            verify = "本轮仍在执行，请回查练习记录，避免重复试订。";
        }
        return new Item(task.taskId(), task.title(), task.fromDays(), task.toDays(), issue.check(), issue.title(),
                state, issue.failed(), issue.fixed(), action, verify, latest == null ? 0 : latest.attempt(), latest,
                failures, RegressionChecklist.risk(current, latest));
    }

    public static String action(String check, int days) {
        return switch (check) {
            case "LAST_QUERY" -> "查询门店当地日期的第 " + days + " 天，确认仍可查看空位。";
            case "LAST_CREATE" -> "用第 " + days + " 天同一空位连续验证查询与下单，确认首次下单返回 201 和已确认的预约。";
            case "OUTSIDE_QUERY" -> "查询第 " + (days + 1) + " 天的空位，确认返回 422 OUTSIDE_BOOKING_WINDOW。";
            case "OUTSIDE_CREATE" -> "用第 " + days + " 天查到的座位尝试预订第 " + (days + 1)
                    + " 天，确认返回 422 OUTSIDE_BOOKING_WINDOW。";
            case "LAST_REPLAY" -> "在第 " + days + " 天订座，原样重放同一请求，确认返回 200 和原预约号。";
            case "CHECK_SAVED" -> "在第 " + days + " 天订座，重放请求并尝试超限下单后，回查首单的座位、时段和确认状态。";
            case "OLD_ORDER" -> "按当前 " + days + " 天上限，核对最近一次连接检查中变更前已确认旧单的回查与重放自测。";
            default -> throw new IllegalArgumentException("未知专项检查");
        };
    }
}

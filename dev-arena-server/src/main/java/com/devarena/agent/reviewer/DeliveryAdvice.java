package com.devarena.agent.reviewer;

import java.util.Comparator;
import java.util.List;

import com.devarena.clienttask.ClientTask.Stage;
import com.devarena.clienttask.DeliveryReceipt.Status;
import com.devarena.clienttask.DeliveryReview;
import com.devarena.clienttask.DeliveryReview.Blocker;
import com.devarena.clienttask.DeliveryReview.Issue;
import com.devarena.clienttask.DeliveryReview.Task;
import com.devarena.clienttask.RegressionChecklist.Summary;
import com.devarena.clienttask.RegressionNotebook.Practice;
import com.devarena.clienttask.RegressionNotebook.State;
import com.fasterxml.jackson.annotation.JsonInclude;

/** 交付练习独立于计分项。复盘时只使用同一快照内的业务结论，不推测实现方式。 */
public record DeliveryAdvice(DeliveryReview performance, long taskId, String goal, String evidence,
                             String action, String verify, String question,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Practice practice,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Summary regression) {

    public boolean consistent(long projectId) {
        return performance != null && performance.consistent(projectId, taskId)
                && (practice == null || practice.consistent(performance))
                && (regression == null || practice != null && regression.consistent(performance.totals().issues()))
                && goal != null && evidence != null && action != null && verify != null && question != null;
    }

    static DeliveryAdvice prepare(DeliveryReview review, Practice practice, Summary regression) {
        if (review == null || review.tasks().isEmpty()) {
            return null;
        }
        // 确认交付后可能同一事务发来下一封信。先讲清上次修复，再开始下一题。
        var tasks = review.tasks();
        var current = tasks.getFirst();
        var task = current.stage() == Stage.RECEIVED || current.stage() == Stage.SUPERSEDED
                ? tasks.stream().filter(t -> t.stage() == Stage.DELIVERED).findFirst().orElse(current)
                : current;
        var prefix = "来信提出把预约上限从 " + task.fromDays() + " 天改为 " + task.toDays() + " 天。";
        var open = task.issues().stream().filter(i -> i.fixed() == null)
                .max(Comparator.comparingInt(i -> i.failed().attempt())).orElse(null);
        var fixed = task.issues().stream().filter(i -> i.fixed() != null)
                .max(Comparator.comparingInt(i -> i.fixed().attempt())).orElse(null);
        var evidence = prefix + observation(task, open, fixed);
        var selected = practice != null && practice.taskId() == task.taskId() ? practice : null;
        var lesson = lesson(task, open, fixed, selected, regression);
        return new DeliveryAdvice(review, task.taskId(), lesson.goal(), evidence, lesson.action(), lesson.verify(),
                questions(task.stage(), regression).getFirst(), practice, regression);
    }

    private static String observation(Task task, Issue open, Issue fixed) {
        if (task.stage() == Stage.SUPERSEDED) {
            return "其他审批已经替代这封来信，原记录只供回看。";
        }
        if (task.lastStatus() == Status.BLOCKED) {
            return "第 " + task.attempts() + " 次试订待核实，不能据此判断实现有误。";
        }
        if (task.lastStatus() == Status.REVIEWING) {
            return "第 " + task.attempts() + " 次试订还没有结论。";
        }
        if (task.lastStatus() == Status.PASSED) {
            String accepted = "第 " + task.attempts() + " 次交付获甲方确认。";
            if (open != null) {
                return accepted + "此前「" + open.title() + "」仍缺少通过证据。";
            }
            if (fixed != null) {
                return accepted + "「" + fixed.title() + "」第 " + fixed.failed().attempt()
                        + " 次未通过，第 " + fixed.fixed().attempt() + " 次已通过。";
            }
            return accepted + "首次有明确业务结论的交付就通过了。";
        }
        if (open != null) {
            return "平台验收通过后，第 " + open.failed().attempt() + " 次交付的「" + open.title() + "」未通过。";
        }
        if (task.stage() == Stage.DELIVERED) {
            return "旧版已有交付凭证，未保存专项检查结果。";
        }
        return "这封来信还没有专项试订记录。";
    }

    private record Lesson(String goal, String action, String verify) {
    }

    private static Lesson lesson(Task task, Issue open, Issue fixed, Practice practice, Summary regression) {
        if (task.stage() == Stage.SUPERSEDED) {
            return new Lesson("核对现行约定", "查看后续审批和当前项目规则，保留旧任务的历史证据。",
                    "能按审批记录说明哪一版规则仍然有效。");
        }
        if (task.blocker() == Blocker.CLEANUP || task.blocker() == Blocker.INTERRUPTED) {
            return new Lesson("先核实试订与清理", "暂停下单。按原回执的请求号核对预约、取消结果和座位状态。",
                    "确认已没有遗留试订后，再按当前来信进度复测和交付。");
        }
        if (regression != null && regression.cleanupReviews() > 0) {
            return new Lesson("先核实练习中的试订与清理", "打开回归清单，按原练习回执核对试订、取消结果和座位状态。",
                    "确认没有遗留预约后再复测。交付进度请以王经理的来信为准。");
        }
        String action = practice == null ? "按当前项目规则复测最后一天和超限第一天，核对查询、下单和重复提交。" : practice.action();
        if (practice != null && practice.state() == State.REGRESSED &&
                (task.stage() == Stage.READY || task.stage() == Stage.DELIVERED || task.stage() == Stage.REWORK)) {
            return new Lesson("先修复再次失败的返工项", action, practice.verify());
        }
        return switch (task.stage()) {
            case REVIEWING -> new Lesson("等待甲方试订完成", "稍后刷新来信查看回执，避免重复提交。",
                    "以同一轮保存的回执核对结论和清理情况。");
            case BLOCKED -> new Lesson("核实试订条件",
                    task.blocker() == Blocker.NO_SEAT ? "先确认最后一天有可供试订的空位，再检查连接、复测。"
                            : "核对当前预约规则、接入状态和中断的检查项，恢复条件后复测。",
                    "用新报告交付，核对甲方业务结论和清理结果。");
            case REWORK -> new Lesson(practice != null && practice.state() == State.VERIFIED
                    ? "用新报告确认返工项" : "复现并修复返工项", action,
                    "重新验收，用新合格报告再次交付。核对同一项通过及试订清理结果。");
            case READY -> new Lesson(task.attempts() > 0 ? "用新报告重新交付" : "提交首次交付",
                    regression != null && regression.verified() < regression.total()
                            ? "平台报告已满足交付条件。建议先核对回归清单中的风险，再决定是否向王经理交付。"
                            : "最新平台报告已满足交付条件。回到来信，核对报告后向王经理交付。",
                    "收到专项回执后核对检查项、甲方结论和清理结果。");
            case MAPPING -> new Lesson("核对新版需求关联", "确认当前需求版本覆盖最后一天和超限第一天。",
                    "两项用例关联到同一版需求后再复测。");
            case RETEST -> new Lesson("复测当前预约规则", "核对应用上限和接入状态，针对现行需求重新验收。",
                    "来信中出现可交付的新报告，旧回执只用来对照。");
            case DELIVERED -> {
                if (task.lastStatus() == null) {
                    yield new Lesson("回看旧版交付凭证", "从原报告核对当时的验收范围，不补做历史试订。",
                            "能说明当时确认了什么、哪些专项没有记录。");
                }
                if (open != null) {
                    yield new Lesson("补充旧单兼容性证据", action,
                            "在隔离样本上确认原预约可查、原请求可重放，再记录结论。");
                }
                yield new Lesson(fixed == null ? "保留交付边界用例" : "把返工项补成回归测试",
                        action, "在独立练习环境中对照修改前后的结果，确认新规则生效、原有行为未退化。");
            }
            default -> new Lesson("梳理甲方的新约定", "对照来信和原需求，说明查空位、订座和存量预约分别受什么影响。",
                    "能说明最后一天和次日的预期，并区分提议与已批准的规则。");
        };
    }

    // 模型只能选择一个复盘问题，不能改写业务结论、练习或验证依据。
    static List<String> questions(Stage stage, Summary regression) {
        if (regression != null && regression.cleanupReviews() > 0) {
            return List.of("怎样根据练习回执核实试订已清理？", "再次下单前怎样确认座位已释放？");
        }
        if (regression != null && stage != Stage.BLOCKED && stage != Stage.REVIEWING) {
            if (regression.failed() > 0) {
                return List.of("对照交付和复测回执，哪一步再次偏离预期？", regression.repeated() > 0
                        ? "哪些历史练习曾反复失败，怎样避免问题重现？" : "如何验证修复没有影响清单中的其他项目？");
            }
            if (regression.blocked() > 0) {
                return List.of("哪些练习还需核对进度或前置条件？", "怎样区分复测受阻和业务检查失败？");
            }
            if (regression.stale() > 0) {
                return List.of("旧回执为何不能说明当前版本已通过？", "怎样按现行规则重新验证历史返工项？");
            }
            if (regression.pending() > 0) {
                return List.of("交付前还有哪些返工项缺少当前验证？", "怎样分别验证新预约和已确认的旧预约？");
            }
            if (regression.repeated() > 0) {
                return List.of("曾反复失败的项目已经验证，如何避免下次退化？", "如何将容易退化的边界保留为回归测试？");
            }
            return List.of("回归清单全部通过后，如何核实正式交付结果？", "下次变更后，哪些边界值得优先复测？");
        }
        return switch (stage) {
            case BLOCKED, REVIEWING -> List.of("还缺哪些证据才能判断这次交付？", "再次试订前怎样排除遗留预约？");
            case DELIVERED, REWORK, READY -> List.of("哪一条回归测试能在交付前发现同类问题？", "怎样分别验证新预约和已确认的旧预约？");
            default -> List.of("怎样区分现行规则与甲方的新提议？", "哪些查询和写入操作需要一起验证？");
        };
    }

    Task task() {
        return performance.tasks().stream().filter(t -> t.taskId() == taskId).findFirst().orElseThrow();
    }

    DeliveryAdvice withQuestion(String selected) {
        return new DeliveryAdvice(performance, taskId, goal, evidence, action, verify, selected, practice, regression);
    }
}

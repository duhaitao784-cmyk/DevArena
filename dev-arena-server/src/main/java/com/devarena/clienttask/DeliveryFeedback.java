package com.devarena.clienttask;

import com.devarena.acceptance.AcceptanceReport.CleanupStatus;
import com.devarena.acceptance.AcceptanceReport.Status;

/** 事实、结论和下一步由受控回执决定。真实模型仅能补充同一主题的一句业务请求。 */
public record DeliveryFeedback(Source source, String focus, String message, String nextStep,
                               String comment, String provider, String executionId) {
    public enum Source { DEMO, LIVE, FALLBACK }

    public static DeliveryFeedback local(int fromDays, int last, DeliveryReceipt.Inspection result) {
        int outside = last + 1;
        if (result.cleanup().status() == CleanupStatus.REVIEW_REQUIRED) {
            return local("CLEANUP", "我还没法确认试订的座位都释放了，先别再下单。",
                    "先在原应用按请求号核对测试预约和座位，再检查连接并重新验收。");
        }
        for (var check : result.checks()) {
            if (check.status() == Status.BLOCKED) {
                return switch (check.code()) {
                    case "NO_AVAILABLE_SEAT", "SEAT_CONFLICT" -> local("NO_SEAT",
                            "我试订第 " + last + " 天时没拿到空位，这次还无法判断能不能正常订座。",
                            "确认最后一天的测试时段有空位，再重新验收。");
                    default -> local("UNAVAILABLE", "这次试订没能顺利完成，我还不能确认改动是否合适。",
                            "查看中断的检查项，核对应用和连接后重新验收。");
                };
            }
            if (check.status() != Status.FAILED) {
                continue;
            }
            if ("INVALID_APPLICATION_RESPONSE".equals(check.code())) {
                return local("RESPONSE", "试到「" + check.title() + "」时，系统返回的内容和请求对不上。",
                        "请按接口约定核对返回值，再重新验收。");
            }
            return switch (DeliveryInspection.Step.valueOf(check.id())) {
                case LAST_QUERY -> local(check.id(), "第 " + last + " 天还在预约范围里，我却查不了空位。",
                        "请检查最后一天的查询边界，确认包含当天。");
                case OUTSIDE_QUERY -> local(check.id(), "第 " + outside + " 天已经超出上限，查询时却没按约定提示。",
                        "请核对超限查询的状态码和业务错误码。");
                case LAST_CREATE -> local(check.id(), "第 " + last + " 天能查到空位，提交时"
                                + ("OUTSIDE_BOOKING_WINDOW".equals(check.code()) ? "却提示超出预约范围。" : "却没能正常订到座位。"),
                        "请让查空位和创建预约使用同一条规则，再试一次最后一天的下单。");
                case LAST_REPLAY -> local(check.id(), "顾客再点一次提交，没能按约定拿到原来的预约。",
                        "请检查同一请求重复提交时的返回状态和预约编号。");
                case OUTSIDE_CREATE -> local(check.id(), "第 " + outside + " 天查空位时已经提示超限，"
                                + ("CREATION_ALLOWED".equals(check.code()) ? "直接提交却还能拿到预约。" : "下单时的提示却对不上。"),
                        "请让新建预约也拒绝超限日期，并返回约定的业务错误码。");
                case CHECK_SAVED -> local(check.id(), "试订后再查，没能核对上刚才确认的那笔预约。",
                        "请确认重复提交和超限请求不会改动已经确认的预约。");
            };
        }
        if ("FAILED".equals(result.existingOrder())) {
            return local("OLD_ORDER", "旧单样本没通过。之前订好第 " + fromDays + " 天的顾客，应该还能查到原预约。",
                    "请在应用中回查已确认的旧预约，用原请求重试也应返回同一笔订单。");
        }
        if (result.verdict() != DeliveryReceipt.Status.PASSED) {
            return local("UNAVAILABLE", "这轮还有没核对完的地方，等核实后我再确认。",
                    "请检查旧单自测、专项检查和清理结果，再重新验收。");
        }
        return local("ACCEPTED", "第 " + last + " 天能查也能订，重复提交拿到的是同一笔预约。第 " + outside
                        + " 天查空位和下单都提示超限。这个改动我收下了！",
                "本次专项验收通过，试订已清理。可以回看记录或查看其他来信。");
    }

    /** 仅对比本任务上一次明确失败、这次有通过证据的步骤。 */
    DeliveryFeedback after(DeliveryReceipt previous, DeliveryReceipt.Inspection current) {
        if (!"ACCEPTED".equals(focus) || previous == null || previous.status() != DeliveryReceipt.Status.REWORK) {
            return this;
        }
        String fixed = null;
        if ("FAILED".equals(previous.inspection().existingOrder()) && "PASSED".equals(current.existingOrder())) {
            fixed = "旧单回查与重放";
        }
        for (var check : previous.inspection().checks()) {
            if (check.status() == Status.FAILED && current.checks().stream().anyMatch(
                    step -> step.id().equals(check.id()) && step.status() == Status.PASSED)) {
                fixed = DeliveryInspection.Step.valueOf(check.id()).title;
                break;
            }
        }
        if (fixed == null) {
            return this;
        }
        String update = "上次没通过的「" + fixed + "」，这次通过了。";
        return new DeliveryFeedback(source, focus, update + message, nextStep, comment, provider, executionId);
    }

    static DeliveryFeedback stale() {
        return local("STALE", "验收期间项目或交付依据发生了变化，这次结果先留作记录。",
                "请核对当前来信、规则和接入状态，再决定是否需要复测。");
    }

    static DeliveryFeedback interrupted() {
        return local("INTERRUPTED", "这次试订中断了，还不能确认订单和清理情况。",
                "请按原请求号核对学员应用，清理确认后重新验收。不要重发旧的下单请求。");
    }

    private static DeliveryFeedback local(String focus, String message, String nextStep) {
        return new DeliveryFeedback(Source.DEMO, focus, message, nextStep, null, null, null);
    }

    DeliveryFeedback withComment(String text, String model, String trace) {
        return new DeliveryFeedback(text == null ? Source.FALLBACK : Source.LIVE,
                focus, message, nextStep, text, model, trace);
    }
}

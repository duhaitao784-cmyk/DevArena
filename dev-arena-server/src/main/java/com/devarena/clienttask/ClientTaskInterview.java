package com.devarena.clienttask;

import java.util.Optional;

import com.devarena.conversation.model.ChatSession;
import com.devarena.requirement.entity.RequirementChangeRequest.Status;
import com.devarena.requirement.mapper.RequirementChangeRequestMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 仅在这封来信的专用会话中补充背景。改动原因、影响等学员输入不会成为系统指令。 */
@Service
@Profile("mysql")
public class ClientTaskInterview {

    private final ClientTaskMapper tasks;
    private final RequirementChangeRequestMapper requests;
    private final DeliveryHistory deliveries;

    public ClientTaskInterview(ClientTaskMapper tasks, RequirementChangeRequestMapper requests, DeliveryHistory deliveries) {
        this.tasks = tasks;
        this.requests = requests;
        this.deliveries = deliveries;
    }

    public record Brief(String instruction, String current, String clarification) {
        public String answer(boolean includesPolicy) {
            return includesPolicy ? clarification : current + clarification;
        }
    }

    @Transactional(readOnly = true)
    public Optional<Brief> forTurn(ChatSession session, String question) {
        if (session.projectId() == null || session.conversationId() == null || !"study-room".equals(session.scenarioId())) {
            return Optional.empty();
        }
        var task = tasks.interview(session.projectId(), session.conversationId());
        if (task == null) {
            return Optional.empty();
        }
        var source = requests.activeWindow(session.projectId());
        long id = source == null ? 0 : source.getId();
        int days = source == null ? task.fromDays() : source.getWindowToDays();
        boolean applied = task.requestStatus() == Status.APPROVED && task.requestId() == id;
        String current = "现在最多提前 " + days + " 天预约。";
        String position;
        if (applied) {
            position = task.deliveredRunId() == null ? "这次变更已经批准，请按新上限复测后交付。"
                    : "这次变更已经交付了，谢谢你。";
        } else if (task.baseChangeId() != id) {
            position = "那封来信里的方案已被后来的变更替代，请按现在的上限执行。";
        } else {
            String state = task.requestStatus() == Status.REJECTED ? "上次方案被驳回了，可以再商量。"
                    : task.requestStatus() == Status.PENDING ? "方案还在审核中。" : "";
            position = state + "我希望改成 " + task.toDays() + " 天，批准前仍按 " + days + " 天执行。";
        }
        boolean proposed = task.baseChangeId() == id;
        int boundary = proposed ? task.toDays() : days;
        String dates = (proposed ? "如果获批，" : "") + "今天算第 0 天，第 " + boundary
                + " 天还可以订，第 " + (boundary + 1) + " 天就不能订了。";
        String orders = "已经确认的预约要保留，顾客可以按原计划来。新上限只影响查空位和新建预约。";
        var challenge = ClientChallenge.valueOf(task.kind());
        var last = deliveries.latest(task.projectId(), task.id());
        String review = last == null ? "" : last.status() == DeliveryReceipt.Status.REVIEWING
                ? "我正在试订，请等本次专项验收结束。"
                : "这封来信的第 " + last.attempt() + " 次交付反馈是：" + last.feedback().message()
                        + last.feedback().nextStep();
        String instruction = "\n\n【这次来信的澄清】\n你之前主动提出了「" + challenge.title + "」。"
                + challenge.reason + current + position + dates + orders + review
                + "以本轮审批状态为准。区分提议与现行要求，不要自行批准、承诺已改代码或改写历史。";
        boolean existing = question.contains("已订") || question.contains("已有") || question.contains("之前")
                || question.contains("原来") || question.contains("影响") || question.contains("旧")
                || question.contains("订单") || question.contains("订好") || question.contains("已确认");
        boolean why = question.contains("为什么") || question.contains("原因") || question.contains("考虑")
                || question.contains("想解决") || question.contains("目的");
        boolean asksReview = question.contains("反馈") || question.contains("交付") || question.contains("验收")
                || question.contains("返工") || question.contains("试订") || question.contains("哪里");
        String detail = asksReview && !review.isEmpty() ? review : existing ? orders : why ? challenge.reason : dates;
        return Optional.of(new Brief(instruction, current, position + detail));
    }
}

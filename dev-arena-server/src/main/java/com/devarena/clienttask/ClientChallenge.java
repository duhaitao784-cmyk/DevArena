package com.devarena.clienttask;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** 甲方的业务事件由服务端选择，模型只参与后续澄清。来信原文随事件保存。 */
enum ClientChallenge {
    HOLIDAY(7, 10, "寒假提前订座",
            "寒假里有学生要提前安排返乡和自习时间，只有一周的余量，行程不太好定。",
            "快放寒假了，很多学生想早点安排座位。现在最多提前 7 天订，能不能延长到 10 天？已经订好的座位会受影响吗？"),
    RESTORE(10, 7, "假期结束，恢复常规预约",
            "开学后大家按课表每周安排自习，提前太久订座容易遇到调课，还是按一周来更合适。",
            "寒假结束了，咱们把提前预约的上限从 10 天恢复到 7 天吧。之前订到第 8 至 10 天的同学还能按原计划来吗？"),
    EXAM(7, 3, "考试周缩短预约周期",
            "考试周座位很紧张，提前一周就订满了。我希望临时要复习的同学也能订到座位。",
            "最近备考的学生多，座位提前一周就订满了。考试周能不能把提前预约的上限从 7 天缩短到 3 天？我想让临时需要座位的同学也有机会。");

    final int fromDays;
    final int toDays;
    final String title;
    final String reason;
    final String message;

    ClientChallenge(int fromDays, int toDays, String title, String reason, String message) {
        this.fromDays = fromDays;
        this.toDays = toDays;
        this.title = title;
        this.reason = reason;
        this.message = message;
    }

    static Optional<ClientChallenge> next(int days, List<ClientTaskMapper.Row> prior) {
        return Arrays.stream(values()).filter(candidate -> candidate.fromDays == days)
                .filter(candidate -> prior.stream().noneMatch(row -> row.kind().equals(candidate.name())))
                .findFirst();
    }
}

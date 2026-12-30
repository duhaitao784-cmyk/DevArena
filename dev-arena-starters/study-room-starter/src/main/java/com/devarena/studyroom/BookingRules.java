package com.devarena.studyroom;

/** 当前学员应用要实现的预约上限。根据项目获批的变更调整后，重新运行自测并重建应用。 */
public final class BookingRules {

    // 今天算第 0 天，允许 1 至 30。平台独立按项目审批记录验收。
    public static final int MAX_DAYS_AHEAD = 7;

    private BookingRules() {
    }
}

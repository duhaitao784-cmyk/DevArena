package com.devarena.studyroom;

import java.time.LocalDateTime;

/** 第一题。查空位和创建预约共用这个判断，传入的两个时间都已经是门店当地时间。 */
public final class BookingWindow {

    private BookingWindow() {
    }

    /**
     * @param now   店内现在的时间，由系统传入
     * @param start 顾客选择的开始时间
     * @return 是否允许预约这个开始时间
     */
    public static boolean allows(LocalDateTime now, LocalDateTime start) {
        // TODO 问王经理最早和最晚能订什么时候。用传入的时间实现规则，再跑 BookingWindowExercise。
        return true;
    }
}

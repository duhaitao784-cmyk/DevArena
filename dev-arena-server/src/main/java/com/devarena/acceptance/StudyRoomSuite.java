package com.devarena.acceptance;

import java.util.Arrays;
import java.util.List;

import com.devarena.integration.model.StudyRoomAction;

/** 对外展示的用例和实际执行顺序共用这份定义。具体时段由当前场景生成。 */
public record StudyRoomSuite(String suiteVersion, String scenarioId, List<String> requiredCapabilities,
                             List<Case> cases) {

    // 用例版本只随验收标准变化。新增历史查询不改变这 15 项检查的含义。
    static final String VERSION = "0.5.3";

    public record Case(String id, String title, String expected) {
    }

    enum Step {
        LAST_BOOKABLE_DAY("预约窗口末日", "最后一个允许预约的日期仍可查询"),
        OUTSIDE_WINDOW("超出预约窗口", "再晚一天返回 422 OUTSIDE_BOOKING_WINDOW"),
        OUTSIDE_HOURS("营业时间外", "查询非营业时段返回 422 OUTSIDE_BUSINESS_HOURS"),
        SELECT_SEAT("选择空位", "找到明天连续两小时可用的座位"),
        CREATE("顾客 A 预约", "首次创建返回 201 和 CONFIRMED"),
        REPLAY_CREATE("原请求重放", "同一请求编号重试返回 200 和同一笔预约"),
        QUERY_CONFIRMED("核对预约", "原顾客能查到完整且一致的已确认预约"),
        HIDE_OCCUPIED("检查部分重叠时段", "重叠时段的空位列表不再包含该座位"),
        REJECT_OVERLAP("顾客 B 抢座", "部分重叠的预约返回 409 SEAT_CONFLICT"),
        ADJACENT("检查相邻时段", "从上一单结束时刻起该座位仍可选"),
        CANCEL("顾客 A 取消", "返回原预约且状态为 CANCELLED"),
        REPLAY_CANCEL("重复取消", "再次取消返回相同结果"),
        QUERY_CANCELLED("核对取消状态", "已取消的原预约仍可查询，其他字段保持不变"),
        RELEASE("核对空位恢复", "原时段的空位列表再次包含该座位"),
        REBOOK("顾客 B 重新预约", "原时段可创建一笔编号不同的新预约");

        final Case definition;

        Step(String title, String expected) {
            definition = new Case(name(), title, expected);
        }

        Case forWindow(int days) {
            return switch (this) {
                case LAST_BOOKABLE_DAY -> new Case(name(), definition.title(), "第 " + days + " 天仍可查询空位");
                case OUTSIDE_WINDOW -> new Case(name(), definition.title(),
                        "第 " + (days + 1) + " 天返回 422 OUTSIDE_BOOKING_WINDOW");
                default -> definition;
            };
        }
    }

    public static StudyRoomSuite current() {
        return new StudyRoomSuite(VERSION, "study-room",
                Arrays.stream(StudyRoomAction.values()).map(Enum::name).toList(),
                Arrays.stream(Step.values()).map(step -> step.definition).toList());
    }

    static StudyRoomSuite forWindow(int days) {
        var suite = current();
        return new StudyRoomSuite(VERSION, suite.scenarioId(), suite.requiredCapabilities(),
                Arrays.stream(Step.values()).map(step -> step.forWindow(days)).toList());
    }
}

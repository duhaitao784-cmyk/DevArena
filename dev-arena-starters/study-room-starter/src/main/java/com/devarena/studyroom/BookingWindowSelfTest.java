package com.devarena.studyroom;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** 和 IDEA 自测使用相同输入。只在应用启动时检查一次，不使用真实日程表、系统时钟或通知。 */
record BookingWindowSelfTest(String suiteVersion, String buildId, Map<String, String> results) {

    static final LocalDateTime NOW = LocalDateTime.parse("2030-12-29T10:30");

    record Example(String id, String title, LocalDateTime start, boolean expected) {
        Example(String id, String title, String start, boolean expected) {
            this(id, title, LocalDateTime.parse(start), expected);
        }
    }

    static final List<Example> EXAMPLES = List.of(
            new Example("YESTERDAY", "昨天", "2030-12-28T11:00", false),
            new Example("PAST_TODAY", "今天已经过去", "2030-12-29T10:29", false),
            new Example("NOW", "正好现在", "2030-12-29T10:30", true),
            new Example("LATER_TODAY", "今天晚些时候", "2030-12-29T11:00", true),
            new Example("TOMORROW", "明天", "2030-12-30T08:00", true),
            new Example("LAST_EVENING", "跨年后的第七天", "2031-01-05T21:00", true),
            new Example("DAY_EIGHT", "第八天一早", "2031-01-06T08:00", false));

    static BookingWindowSelfTest run() {
        var outcomes = new LinkedHashMap<String, String>();
        for (var example : EXAMPLES) {
            outcomes.put(example.id(), check(() -> BookingWindow.allows(NOW, example.start()) == example.expected()));
        }
        outcomes.put("BOTH_ACTIONS", check(BookingWindowSelfTest::bothRejectDayEight));
        return new BookingWindowSelfTest("1", fingerprint(), Map.copyOf(outcomes));
    }

    private static String check(BooleanSupplier test) {
        try {
            return test.getAsBoolean() ? "PASSED" : "FAILED";
        } catch (RuntimeException | AssertionError ex) {
            // 一项未实现也要能启动练习。异常内容不进入应用清单。
            return "ERROR";
        }
    }

    private static boolean bothRejectDayEight() {
        var zone = ZoneId.of("Asia/Shanghai");
        var clock = Clock.fixed(NOW.atZone(zone).toInstant(), zone);
        var schedule = new ReservationService(clock).schedule(1);
        var slot = new TimeSlot(NOW.toLocalDate().plusDays(8), LocalTime.of(9, 0), LocalTime.of(10, 0));
        var booking = new ReservationService.Booking("r1", "alice", "S001", slot);
        boolean query = rejected(() -> schedule.available(slot));
        boolean create = rejected(() -> schedule.create(booking));
        return query && create;
    }

    private static boolean rejected(Runnable action) {
        try {
            action.run();
            return false;
        } catch (BookingException ex) {
            return "OUTSIDE_BOOKING_WINDOW".equals(ex.getMessage());
        }
    }

    // 同一份编译代码重启时标识不变。只用于区分练习实现，不代表可信评分。
    private static String fingerprint() {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (var type : List.of(BookingWindow.class, TimeSlot.class, ReservationService.class,
                    ReservationService.Schedule.class, BookingWindowSelfTest.class)) {
                try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
                    if (in == null) throw new IOException("缺少练习类文件");
                    digest.update(in.readAllBytes());
                }
            }
            return HexFormat.of().formatHex(digest.digest(), 0, 8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

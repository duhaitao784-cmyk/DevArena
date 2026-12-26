package com.devarena.integration.model;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import com.devarena.common.exception.ApiException;
import com.fasterxml.jackson.annotation.JsonAnySetter;

/** 门店本地日期和分钟级时段。平台只校验契约格式，营业时间和预约规则由学员应用执行。 */
public final class StudyRoom {

    public static final String ID = "[A-Za-z0-9][A-Za-z0-9_-]{0,63}";

    private StudyRoom() {
    }

    public static void requireId(String value) {
        if (!validId(value)) {
            throw ApiException.invalid("编号须为 1 至 64 位英文字母、数字、下划线或短横线，以字母或数字开头");
        }
    }

    public static boolean validId(String value) {
        return value != null && value.matches(ID);
    }

    public static boolean validSlot(String date, String startTime, String endTime) {
        if (date == null || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || date.startsWith("0000")
                || startTime == null || !startTime.matches("[0-9]{2}:[0-9]{2}")
                || endTime == null || !endTime.matches("[0-9]{2}:[0-9]{2}")) {
            return false;
        }
        try {
            LocalDate.parse(date);
            return LocalTime.parse(startTime).isBefore(LocalTime.parse(endTime));
        } catch (DateTimeException ex) {
            return false;
        }
    }

    public static void requireSlot(String date, String startTime, String endTime) {
        if (!validSlot(date, startTime, endTime)) {
            throw ApiException.invalid("请提供有效的 yyyy-MM-dd 日期及同一天内起止递增的 HH:mm 时段");
        }
    }

    public record Create(String requestId, String customerId, String seatId, String date, String startTime, String endTime) {

        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("创建预约包含不支持的字段");
        }
    }

    public record Cancel(String customerId) {

        @JsonAnySetter
        void rejectUnknownField(String name, Object value) {
            throw new IllegalArgumentException("取消预约仅接受顾客编号");
        }
    }

    public record Availability(long projectId, String date, String startTime, String endTime,
                               List<String> availableSeatIds) {
        public Availability {
            availableSeatIds = List.copyOf(availableSeatIds);
        }
    }

    public enum Status { CONFIRMED, CANCELLED }

    public record Reservation(long projectId, String reservationId, String requestId, String customerId, String seatId,
                              String date, String startTime, String endTime, Status status) {
    }
}

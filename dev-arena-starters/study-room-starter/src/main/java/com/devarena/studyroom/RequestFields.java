package com.devarena.studyroom;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;

import static com.devarena.studyroom.BookingException.invalidRequest;

/** 平台用 GET 查询串或 POST 表单传参。拒绝重复字段和混用两种来源的写入。 */
final class RequestFields {

    private final Map<String, String[]> fields;
    final long projectId;

    RequestFields(HttpServletRequest request, String... names) {
        var headers = Collections.list(request.getHeaders("X-DevArena-Project-Id"));
        if (headers.size() != 1 || !headers.get(0).matches("[1-9][0-9]{0,18}")) {
            throw invalidRequest();
        }
        projectId = Long.parseLong(headers.get(0));
        if (request.getMethod().equals("POST")) {
            var type = request.getContentType();
            if (request.getQueryString() != null || type == null
                    || !"application/x-www-form-urlencoded".equalsIgnoreCase(type.split(";", 2)[0].strip())) {
                throw invalidRequest();
            }
        }
        fields = request.getParameterMap();
        if (!fields.keySet().equals(Set.of(names)) || fields.values().stream().anyMatch(v -> v.length != 1)) {
            throw invalidRequest();
        }
    }

    String id(String name) {
        return checkedId(fields.get(name)[0]);
    }

    static String checkedId(String id) {
        if (!id.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
            throw invalidRequest();
        }
        return id;
    }

    TimeSlot slot() {
        String date = fields.get("date")[0];
        String start = fields.get("startTime")[0];
        String end = fields.get("endTime")[0];
        if (date.startsWith("0000") || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                || !start.matches("[0-9]{2}:[0-9]{2}") || !end.matches("[0-9]{2}:[0-9]{2}")) {
            throw invalidRequest();
        }
        return new TimeSlot(LocalDate.parse(date), LocalTime.parse(start), LocalTime.parse(end));
    }
}

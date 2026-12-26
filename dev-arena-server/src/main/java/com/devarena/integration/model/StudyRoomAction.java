package com.devarena.integration.model;

/** 能力名称、HTTP 方法和学员应用路径由协议固定。调用方不能传入 URL。 */
public enum StudyRoomAction {
    QUERY_AVAILABLE_SEATS("GET", "/seats/available"),
    CREATE_RESERVATION("POST", "/reservations"),
    QUERY_RESERVATION("GET", "/reservations/{reservationId}"),
    CANCEL_RESERVATION("POST", "/reservations/{reservationId}/cancel");

    private final String method;
    private final String path;

    StudyRoomAction(String method, String path) {
        this.method = method;
        this.path = "/dev-arena/v1/study-room" + path;
    }

    public String method() {
        return method;
    }

    public String path(String reservationId) {
        if (!path.contains("{reservationId}")) {
            return path;
        }
        if (reservationId == null || !reservationId.matches(StudyRoom.ID)) {
            throw new IllegalArgumentException("预约编号格式不合法");
        }
        return path.replace("{reservationId}", reservationId);
    }
}

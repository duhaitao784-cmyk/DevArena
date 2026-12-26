package com.devarena.common.exception;

import com.devarena.common.response.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;

/** 只携带允许返回给调用者的固定错误信息。 */
public class ApiException extends RuntimeException {

    private static final Logger log = LoggerFactory.getLogger(ApiException.class);

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    protected ApiException(HttpStatus status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message);
    }

    public static ApiException databaseUnavailable(Throwable cause) {
        // 异常正文可能包含 SQL 和消息原文，只记录底层异常类型。
        log.warn("Database operation failed ({})", NestedExceptionUtils.getMostSpecificCause(cause).getClass().getName());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DATABASE_UNAVAILABLE",
                "暂时无法读写训练数据，请稍后再试", cause);
    }

    public HttpStatus status() {
        return status;
    }

    public ApiError error() {
        return new ApiError(code, getMessage());
    }
}

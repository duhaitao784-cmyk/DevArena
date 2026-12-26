package com.devarena.common.exception;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

import com.devarena.common.response.ApiError;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;

public class ChatException extends RuntimeException {

    private static final Logger log = LoggerFactory.getLogger(ChatException.class);

    private final HttpStatus status;
    private final String code;

    private ChatException(HttpStatus status, String code, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
        this.code = code;
    }

    public static ChatException busy() {
        return new ChatException(HttpStatus.CONFLICT, "SESSION_BUSY", "该会话正在回复，请稍后再试", null);
    }

    public static ChatException scenarioNotFound() {
        return new ChatException(HttpStatus.NOT_FOUND, "SCENARIO_NOT_FOUND", "场景不存在", null);
    }

    public static ChatException scenarioMismatch() {
        return new ChatException(HttpStatus.CONFLICT, "SESSION_SCENARIO_MISMATCH",
                "该会话已绑定其他场景，请使用新的会话 ID 切换场景", null);
    }

    public static ChatException modelFailure(Throwable cause) {
        Throwable root = NestedExceptionUtils.getMostSpecificCause(cause);
        // 上游异常正文可能包含请求内容或凭据，日志和响应只使用可控信息。
        log.warn("Model call failed ({})", root.getClass().getName());
        if (root instanceof TimeoutException || root instanceof SocketTimeoutException) {
            return new ChatException(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT", "模型响应超时，请稍后再试", cause);
        }
        return new ChatException(HttpStatus.BAD_GATEWAY, "MODEL_ERROR", "模型调用失败，请检查模型配置或稍后再试", cause);
    }

    public HttpStatus status() {
        return status;
    }

    public ApiError error() {
        return new ApiError(code, getMessage());
    }
}

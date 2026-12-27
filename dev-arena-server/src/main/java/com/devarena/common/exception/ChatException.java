package com.devarena.common.exception;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpStatus;

public class ChatException extends ApiException {

    private static final Logger log = LoggerFactory.getLogger(ChatException.class);

    private ChatException(HttpStatus status, String code, String message, Throwable cause) {
        super(status, code, message, cause);
    }

    public static ChatException busy() {
        return new ChatException(HttpStatus.CONFLICT, "SESSION_BUSY", "该会话正在回复，请稍后再试", null);
    }

    public static ChatException firstTurnAlreadyCommitted() {
        return new ChatException(HttpStatus.CONFLICT, "FIRST_TURN_ALREADY_COMMITTED",
                "该会话已有完整问答，请核对历史，继续提问时移除 firstTurnOnly", null);
    }

    public static ChatException scenarioNotFound() {
        return new ChatException(HttpStatus.NOT_FOUND, "SCENARIO_NOT_FOUND", "场景不存在", null);
    }

    public static ChatException scenarioMismatch() {
        return new ChatException(HttpStatus.CONFLICT, "SESSION_SCENARIO_MISMATCH",
                "该会话已绑定其他场景，请使用新的会话 ID 切换场景", null);
    }

    public static ChatException incompleteStream() {
        return new ChatException(HttpStatus.BAD_GATEWAY, "MODEL_STREAM_INCOMPLETE",
                "模型未完整结束回答，本轮问答未保存，请重试", null);
    }

    public static ApiException modelFailure(Throwable cause) {
        // 应用层预算错误由服务端产生，保留其状态和错误码。
        if (cause instanceof ApiException api) {
            return api;
        }
        Throwable root = NestedExceptionUtils.getMostSpecificCause(cause);
        // 上游异常正文可能包含请求内容或凭据，日志和响应只使用可控信息。
        log.warn("Model call failed ({})", root.getClass().getName());
        if (root instanceof TimeoutException || root instanceof SocketTimeoutException) {
            return new ChatException(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT", "模型响应超时，请稍后再试", cause);
        }
        return new ChatException(HttpStatus.BAD_GATEWAY, "MODEL_ERROR", "模型调用失败，请检查模型配置或稍后再试", cause);
    }

    public static ChatException projectMismatch() {
        return new ChatException(HttpStatus.CONFLICT, "SESSION_PROJECT_MISMATCH",
                "该会话属于其他项目，请使用原项目或新建会话", null);
    }

    public static ChatException incompleteHistory() {
        return new ChatException(HttpStatus.CONFLICT, "INCOMPLETE_HISTORY", "会话历史不完整，请检查数据", null);
    }
}

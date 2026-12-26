package com.devarena.common.exception;

import com.devarena.common.response.ApiError;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidRequest(MethodArgumentNotValidException ex) {
        var error = ex.getBindingResult().getFieldError();
        return badRequest(error == null ? "请求参数不合法" : error.getDefaultMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> invalidJson() {
        return badRequest("请提供格式正确的 JSON 请求体");
    }

    @ExceptionHandler({HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> invalidParameter() {
        return badRequest("路径或查询参数不合法");
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiError> databaseFailure(RuntimeException ex) {
        return failure(ApiException.databaseUnavailable(ex));
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> failure(ApiException ex) {
        // 会话绑定失败时尚未建立 SSE 流，两个接口都返回 JSON。
        return ResponseEntity.status(ex.status()).contentType(MediaType.APPLICATION_JSON).body(ex.error());
    }

    private ResponseEntity<ApiError> badRequest(String message) {
        // SSE 请求在建立流之前校验失败，也使用 JSON 返回 400。
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError("INVALID_REQUEST", message));
    }
}

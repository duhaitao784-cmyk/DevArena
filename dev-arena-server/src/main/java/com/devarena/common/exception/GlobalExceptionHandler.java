package com.devarena.common.exception;

import com.devarena.common.response.ApiError;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.TransactionException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    ResponseEntity<ApiError> missingEndpoint(ErrorResponse ex) {
        return protocolError(ex, "ENDPOINT_NOT_FOUND", "接口不存在或当前运行模式未启用该接口");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiError> unsupportedMethod(HttpRequestMethodNotSupportedException ex) {
        return protocolError(ex, "METHOD_NOT_ALLOWED", "该接口不支持此请求方法");
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<ApiError> notAcceptable(HttpMediaTypeNotAcceptableException ex) {
        return protocolError(ex, "NOT_ACCEPTABLE", "请检查 Accept 请求头，接口无法提供指定的响应格式");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiError> unsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return protocolError(ex, "UNSUPPORTED_MEDIA_TYPE", "请检查 Content-Type 请求头，接口不支持该请求体格式");
    }

    private ResponseEntity<ApiError> protocolError(ErrorResponse ex, String code, String message) {
        // 保留框架返回的 Allow、Accept 等提示。开流前即使只请求了 SSE，错误也可以按 JSON 读取。
        return ResponseEntity.status(ex.getStatusCode()).headers(ex.getHeaders())
                .contentType(MediaType.APPLICATION_JSON).body(new ApiError(code, message));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidRequest(MethodArgumentNotValidException ex) {
        var error = ex.getBindingResult().getFieldError();
        return badRequest(error == null ? "请求参数不合法" : error.getDefaultMessage());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> invalidJson() {
        return badRequest("请提供格式正确的 JSON 请求体");
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ApiError> invalidMethodArguments(HandlerMethodValidationException ex) {
        // 同时校验路径和请求体时，Spring MVC 会把请求体字段错误也放进方法校验结果。
        for (var result : ex.getBeanResults()) {
            var error = result.getFieldError();
            if (error != null) {
                return badRequest(error.getDefaultMessage());
            }
        }
        return invalidParameter();
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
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

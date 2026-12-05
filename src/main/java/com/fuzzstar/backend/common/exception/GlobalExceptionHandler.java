package com.fuzzstar.backend.common.exception;

import com.fuzzstar.backend.common.api.ApiResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ApiResult<Void> handleBiz(BizException e) {
        log.info("业务拒绝: code={}, msg={}", e.getErrorCode().getCode(), e.getMessage());
        return ApiResult.fail(e.getErrorCode(), e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ApiResult<Void> handleValidation(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .orElse("请求参数不合法");
        return ApiResult.fail(ErrorCode.PARAM_INVALID, msg);
    }

    /** 请求体不是合法 JSON 或编码不是 UTF-8 时，属于调用方问题而非服务端故障 */
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ApiResult<Void> handleUnreadable(
            org.springframework.http.converter.HttpMessageNotReadableException e) {
        log.info("请求体解析失败: {}", e.getMessage());
        return ApiResult.fail(ErrorCode.PARAM_INVALID, "请求体必须是 UTF-8 编码的合法 JSON");
    }

    @ExceptionHandler(Exception.class)
    public ApiResult<Void> handleUnexpected(Exception e) {
        log.error("未处理异常", e);
        return ApiResult.fail(ErrorCode.SYSTEM_ERROR);
    }
}

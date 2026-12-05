package com.fuzzstar.backend.common.api;

import com.fuzzstar.backend.common.exception.ErrorCode;

/**
 * 统一响应结构。code 为 0 表示业务成功，其余为业务错误码。
 */
public record ApiResult<T>(int code, String message, T data) {

    public static ApiResult<Void> ok() {
        return new ApiResult<>(0, "ok", null);
    }

    public static <T> ApiResult<T> ok(T data) {
        return new ApiResult<>(0, "ok", data);
    }

    public static ApiResult<Void> fail(ErrorCode errorCode) {
        return new ApiResult<>(errorCode.getCode(), errorCode.getMessage(), null);
    }

    public static ApiResult<Void> fail(ErrorCode errorCode, String message) {
        return new ApiResult<>(errorCode.getCode(), message, null);
    }
}

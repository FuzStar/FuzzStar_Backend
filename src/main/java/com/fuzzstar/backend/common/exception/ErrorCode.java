package com.fuzzstar.backend.common.exception;

/**
 * 业务错误码。code 段约定：4xxxx 为调用方问题，5xxxx 为服务端问题。
 */
public enum ErrorCode {

    SYSTEM_ERROR(50000, "服务器繁忙，请稍后重试"),
    SMS_CONFIG_MISSING(50010, "短信通道未配置"),
    SMS_SEND_FAILED(50011, "短信发送失败"),

    PARAM_INVALID(40000, "请求参数不合法");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}

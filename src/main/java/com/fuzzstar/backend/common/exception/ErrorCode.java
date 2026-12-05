package com.fuzzstar.backend.common.exception;

/**
 * 业务错误码。code 段约定：4xxxx 为调用方问题，5xxxx 为服务端问题。
 */
public enum ErrorCode {

    SYSTEM_ERROR(50000, "服务器繁忙，请稍后重试"),
    SMS_CONFIG_MISSING(50010, "短信通道未配置"),
    SMS_SEND_FAILED(50011, "短信发送失败"),
    MAIL_CONFIG_MISSING(50012, "邮件通道未配置"),
    MAIL_SEND_FAILED(50013, "邮件发送失败"),

    PARAM_INVALID(40000, "请求参数不合法"),
    LOGIN_FAILED(40100, "账号或密码错误"),
    ACCOUNT_LOCKED(40101, "尝试次数过多，请稍后再试"),
    CODE_SEND_TOO_FREQUENT(40102, "发送太频繁，请稍后再试"),
    CODE_INVALID(40103, "验证码错误或已过期"),
    ACCOUNT_EXISTS(40104, "账号已存在"),
    ACCOUNT_BANNED(40105, "账号已被封禁"),
    PROFILE_HIDDEN(40401, "对方未公开兽设档案");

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

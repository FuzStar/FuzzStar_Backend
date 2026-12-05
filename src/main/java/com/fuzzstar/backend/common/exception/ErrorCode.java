package com.fuzzstar.backend.common.exception;

/**
 * 业务错误码。code 段约定：4xxxx 为调用方问题，5xxxx 为服务端问题。
 */
public enum ErrorCode {

    SYSTEM_ERROR(50000, "服务器繁忙，请稍后重试"),
    SEARCH_UNAVAILABLE(50020, "搜索服务暂不可用"),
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
    PROFILE_HIDDEN(40401, "对方未公开兽设档案"),

    MEDIA_NOT_IMAGE(40410, "文件不是支持的图片格式（jpg/png/gif）"),
    MEDIA_TOO_LARGE(40411, "图片超过大小限制"),
    MEDIA_DIMENSION_EXCEED(40412, "图片尺寸超出限制"),
    MEDIA_NOT_FOUND(40413, "图片不存在或已删除"),
    MEDIA_NOT_OWNED(40414, "无权操作该图片"),
    MEDIA_IN_USE(40415, "图片已被动态引用，请先删除相关动态"),
    MEDIA_UPLOAD_LIMIT(40422, "上传太频繁，请稍后再试"),
    POST_NOT_FOUND(40420, "动态不存在或已删除"),
    POST_MEDIA_LIMIT(40421, "一条动态最多配 9 张图"),
    COMMENT_NOT_FOUND(40430, "评论不存在或已删除"),
    COMMENT_LIMIT(40431, "评论太频繁，请稍后再试"),
    FOLLOW_SELF(40432, "不能关注自己"),
    REPORT_DUP(40440, "该内容已在待处理举报中，请勿重复提交"),
    FORBIDDEN(40441, "无权进行该操作"),
    APPEAL_NOT_ALLOWED(40442, "账号当前状态无法提交申诉"),
    APPEAL_LIMIT(40443, "已有待处理的申诉，请耐心等待"),

    SECTION_NOT_FOUND(40450, "版区不存在或已停用"),
    SECTION_EXISTS(40451, "同名版区已存在"),
    TOPIC_NOT_FOUND(40452, "主题不存在或已删除"),
    TOPIC_LOCKED(40453, "主题已锁定，无法回复"),
    REPLY_NOT_FOUND(40454, "回复不存在或已删除"),
    REPLY_LIMIT(40455, "回复太频繁，请稍后再试"),
    TOPIC_LIMIT(40456, "发布太频繁，请稍后再试"),
    TAG_LIMIT(40457, "标签数量或长度超出限制"),
    REACTION_EMOJI_INVALID(40458, "不支持的表情"),
    SOLUTION_NOT_FOUND(40459, "该主题还没有采纳的答案"),
    ROLE_NOT_FOUND(40460, "角色不存在"),
    ROLE_SCOPE_INVALID(40461, "该角色的授权范围无效"),
    CLIENT_NOT_FOUND(40462, "客户端不存在"),
    CLIENT_ID_EXISTS(40463, "客户端 ID 已存在"),
    CLIENT_ID_INVALID(40464, "客户端 ID 不合法（4-50 位字母数字-_）"),
    CLIENT_REDIRECT_INVALID(40465, "回调地址必须为 http/https 绝对地址"),
    CLIENT_SCOPE_INVALID(40466, "scope 不合法（字母数字:._-，最多 10 个）"),
    USER_MUTED(40467, "你已被禁言，暂无法发布内容"),
    USER_TARGET_PROTECTED(40468, "不能对该账号执行此操作");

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

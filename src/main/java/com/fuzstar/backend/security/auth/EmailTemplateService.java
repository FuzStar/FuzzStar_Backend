package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.config.SecurityProperties;
import com.fuzstar.backend.mail.service.DynamicMailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.Map;


/**
 * Branded transactional email templates inspired by the clean editorial layout:
 * warm cream canvas, orange spark mark, serif display heading, black CTA button and compact footer.
 * All dynamic values are HTML-escaped; every email ships HTML + plain-text alternative.
 */
@Service
public class EmailTemplateService {
    private final SecurityProperties securityProperties;
    @Autowired(required = false)
    @Lazy
    private DynamicMailService dynamicMailService;

    public EmailTemplateService(SecurityProperties securityProperties) {
        this.securityProperties = securityProperties;
    }

    public RenderedEmail renderOtp(String purpose, String code, int ttlSeconds) {
        String normalizedPurpose = purpose == null ? "" : purpose.trim().toUpperCase();
        String minutes = String.valueOf(Math.max(1, (ttlSeconds + 59) / 60));
        if (dynamicMailService != null) {
            RenderedEmail custom = dynamicMailService.renderFromDbIfEnabled(
                    "OTP_" + normalizedPurpose,
                    Map.of(
                            "code", code == null ? "" : code,
                            "minutes", minutes,
                            "site", securityProperties.getPublicUrl() == null ? "" : securityProperties.getPublicUrl(),
                            "purpose", normalizedPurpose
                    ));
            if (custom != null) {
                return custom;
            }
        }
        Copy copy = switch (normalizedPurpose) {
            case "REGISTER" -> new Copy("欢迎加入星绒社区", "完成验证即可创建你的星绒社区账号。", "注册账号");
            case "LOGIN" -> new Copy("登录星绒社区", "使用下方验证码完成免密码登录。", "登录账号");
            case "DELETE_ACCOUNT" -> new Copy("确认注销账号", "你正在申请注销账号，账号将进入冷静期。", "查看账号设置");
            case "UNBAN_VERIFY" -> new Copy("解除账号限制", "使用下方验证码完成身份验证并申请解封。", "查看账号状态");
            case "PASSWORD_RESET" -> new Copy("重置登录密码", "使用下方验证码设置新的登录密码。", "前往账号安全");
            default -> new Copy("你的星绒社区验证码", "请在页面中输入下方验证码以继续操作。", "打开星绒社区");
        };
        String safeCode = escape(code);
        String site = escape(securityProperties.getPublicUrl());
        String subject = "星绒社区 · " + copy.title();
        String html = """
                <!doctype html>
                <html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
                <body style="margin:0;padding:0;background:#f5f2ea;color:#141413;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI','PingFang SC','Microsoft YaHei',sans-serif;">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f5f2ea;padding:28px 12px;">
                  <tr><td align="center">
                    <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="max-width:600px;background:#fbf9f4;border:1px solid #e8e2d6;border-radius:18px;overflow:hidden;">
                      <tr><td style="padding:34px 36px 12px 36px;">
                        <div style="font-size:23px;font-weight:700;letter-spacing:-0.5px;color:#141413;">
                          <span style="color:#d97757;font-size:26px;line-height:1;">✷</span>&nbsp;星绒社区
                        </div>
                      </td></tr>
                      <tr><td style="padding:18px 36px 8px 36px;">
                        <h1 style="margin:0 0 16px 0;font-family:Georgia,'Songti SC','SimSun',serif;font-size:36px;font-weight:500;line-height:1.18;letter-spacing:-0.8px;color:#141413;">%s</h1>
                        <p style="margin:0 0 24px 0;font-size:16px;line-height:1.7;color:#4a4740;">%s</p>
                      </td></tr>
                      <tr><td style="padding:0 36px 8px 36px;">
                        <div style="background:#efe9dd;border:1px solid #e2d9c8;border-radius:14px;padding:22px 20px;text-align:center;">
                          <div style="font-size:12px;letter-spacing:1.6px;text-transform:uppercase;color:#7a7468;margin-bottom:8px;">VERIFICATION CODE</div>
                          <div style="font-family:'SFMono-Regular',Consolas,'Liberation Mono',monospace;font-size:36px;font-weight:700;letter-spacing:8px;color:#141413;">%s</div>
                          <div style="margin-top:10px;font-size:13px;color:#7a7468;">验证码 %s 分钟内有效 · 请勿转发给他人</div>
                        </div>
                      </td></tr>
                      <tr><td style="padding:22px 36px 28px 36px;">
                        <a href="%s" style="display:inline-block;background:#141413;color:#ffffff;text-decoration:none;font-size:15px;font-weight:600;padding:13px 24px;border-radius:10px;">%s</a>
                        <p style="margin:22px 0 0 0;font-size:13px;line-height:1.7;color:#7a7468;">如果这不是你本人操作，请忽略此邮件，你的账号不会受到影响。<br>为保障安全，星绒社区工作人员永远不会向你索要验证码。</p>
                      </td></tr>
                      <tr><td style="padding:20px 36px 26px 36px;border-top:1px solid #ebe5d9;">
                        <p style="margin:0;font-size:12px;line-height:1.8;color:#8b8579;">星绒社区 FuzzStar · 全年龄原创兽圈社区<br>无需回复此邮件 · <a href="%s" style="color:#5d584f;text-decoration:underline;">访问星绒社区</a></p>
                      </td></tr>
                    </table>
                  </td></tr>
                </table>
                </body></html>
                """.formatted(escape(copy.title()), escape(copy.description()), safeCode, minutes, site, escape(copy.button()), site);
        String text = "星绒社区\n\n" + copy.title() + "\n" + copy.description()
                + "\n\n验证码：" + code + "\n有效期：" + minutes + " 分钟\n"
                + "如果这不是你本人操作，请忽略此邮件。\n" + securityProperties.getPublicUrl() + "\n";
        return new RenderedEmail(subject, html, text);
    }

    public static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private record Copy(String title, String description, String button) {}
    public record RenderedEmail(String subject, String html, String plainText) {}
}

package com.fuzzstar.backend.common.mail;

import com.fuzzstar.backend.common.exception.BizException;
import com.fuzzstar.backend.common.exception.ErrorCode;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * SMTP 通道实现。配置缺失时在发送时点报错，允许开发环境不配置邮件服务。
 */
@Component
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;

    public SmtpEmailSender(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public void send(String to, String subject, String text) {
        if (!isConfigured()) {
            throw new BizException(ErrorCode.MAIL_CONFIG_MISSING,
                    "请通过 SMTP_HOST / SMTP_USERNAME / SMTP_PASSWORD 配置邮件通道");
        }
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(resolveFrom());
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {
            mailSender.send(message);
        } catch (Exception e) {
            throw new BizException(ErrorCode.MAIL_SEND_FAILED, "邮件投递失败: " + e.getMessage());
        }
    }

    private boolean isConfigured() {
        String host = System.getProperty("spring.mail.host");
        // 配置项经 Environment 注入到 JavaMailSenderImpl，这里直接取实现内部值判断
        if (mailSender instanceof org.springframework.mail.javamail.JavaMailSenderImpl impl) {
            return StringUtils.hasText(impl.getHost()) && StringUtils.hasText(impl.getUsername());
        }
        return StringUtils.hasText(host);
    }

    private String resolveFrom() {
        if (mailSender instanceof org.springframework.mail.javamail.JavaMailSenderImpl impl
                && StringUtils.hasText(impl.getUsername())) {
            return impl.getUsername();
        }
        return "noreply@localhost";
    }
}

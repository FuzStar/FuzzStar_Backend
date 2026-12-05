package com.fuzzstar.backend.common.mail;

/**
 * 邮件发送通道抽象。业务侧只关心收件人与正文，SMTP 细节由实现方处理。
 */
public interface EmailSender {

    void send(String to, String subject, String text);
}

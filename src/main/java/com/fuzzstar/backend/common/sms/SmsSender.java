package com.fuzzstar.backend.common.sms;

/**
 * 短信发送通道抽象。换服务商时新增实现即可，业务侧不感知渠道差异。
 */
public interface SmsSender {

    /**
     * 发送短信。content 为正文，不含签名，签名由实现方按配置拼接在开头。
     */
    void send(String phone, String content);

    /**
     * 查询通道剩余短信条数。
     */
    long remaining();
}

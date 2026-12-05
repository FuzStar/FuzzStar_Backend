package com.fuzzstar.backend.common.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 应用级配置，前缀 fuzstar。密钥类字段一律经环境变量或 .env 注入。
 */
@ConfigurationProperties(prefix = "fuzstar")
public record FuzzstarProperties(Database database, Security security, Jwt jwt, Oidc oidc) {

    /** mysql / mariadb，决定分页方言 */
    public record Database(String type) {
    }

    public record Security(
            Duration accessTokenTtl,
            Duration refreshTokenTtl,
            Duration codeTtl,
            Integer codeMaxAttempts,
            Duration codeResendInterval,
            Integer codeSendPerDay,
            Integer loginMaxFailures,
            Duration lockDuration) {
    }

    /** JWKS 密钥文件路径，文件含私钥，务必限制读取权限 */
    public record Jwt(String keyFile) {
    }

    public record Oidc(String issuer) {
    }
}

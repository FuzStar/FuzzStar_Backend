package com.fuzzstar.backend.common.config;

import com.fuzzstar.backend.common.properties.FuzzstarProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.jwk.source.JWKSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.interfaces.RSAPublicKey;
import java.util.List;
import java.util.UUID;

/**
 * 应用签名密钥。RSA 2048 密钥对同时服务两处：
 * 自有 API 的 JWT 签发校验，以及 OAuth2 授权服务器的 JWKS 端点。
 * 密钥文件含私钥，加载与落盘时都要注意权限。
 */
@Configuration
public class JwkConfig {

    private static final Logger log = LoggerFactory.getLogger(JwkConfig.class);

    @Bean
    public RSAKey applicationRsaKey(FuzzstarProperties props) throws Exception {
        String path = props.jwt() == null ? null : props.jwt().keyFile();
        if (!StringUtils.hasText(path)) {
            log.warn("未配置 OIDC_JWKS_FILE，本次启动使用临时密钥，重启后已签发的令牌全部失效");
            return generate();
        }

        Path file = Path.of(path);
        if (Files.exists(file)) {
            JWKSet set = JWKSet.load(file.toFile());
            RSAKey key = (RSAKey) set.getKeys().get(0);
            log.info("已从 {} 加载签名密钥", file);
            return key;
        }

        RSAKey key = generate();
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        // false 表示序列化结果包含私钥部分
        Files.writeString(file, new JWKSet(key).toString(false));
        restrictPermission(file);
        log.info("已生成新密钥并写入 {}", file);
        return key;
    }

    @Bean
    public JWKSource<SecurityContext> jwkSource(RSAKey rsaKey) {
        return (jwkSelector, context) -> jwkSelector.select(new JWKSet(rsaKey));
    }

    @Bean
    public JwtDecoder jwtDecoder(RSAKey rsaKey) throws JOSEException {
        RSAPublicKey publicKey = rsaKey.toRSAPublicKey();
        return NimbusJwtDecoder.withPublicKey(publicKey).build();
    }

    private RSAKey generate() throws JOSEException {
        return new RSAKeyGenerator(2048)
                .keyUse(KeyUse.SIGNATURE)
                .keyID(UUID.randomUUID().toString())
                .generate();
    }

    private void restrictPermission(Path file) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // 非 POSIX 文件系统（如 Windows）忽略
        }
    }
}

package com.fuzstar.backend.config;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Fail-fast secret hygiene check when running under prod/production profile.
 */
@Component
public class ProductionSecretGuard implements ApplicationRunner {
    private static final String DEFAULT_DEV_KEY = "dev-only-change-me-32-byte-secret!";

    private final Environment env;
    private final BootstrapProperties bootstrapProperties;

    public ProductionSecretGuard(Environment env, BootstrapProperties bootstrapProperties) {
        this.env = env;
        this.bootstrapProperties = bootstrapProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean isProd = Arrays.stream(env.getActiveProfiles())
                .anyMatch(p -> "prod".equalsIgnoreCase(p) || "production".equalsIgnoreCase(p));
        if (!isProd) {
            return;
        }
        String key = bootstrapProperties.getJwkMasterKey();
        if (key == null || key.isBlank() || DEFAULT_DEV_KEY.equals(key) || key.length() < 32) {
            throw new IllegalStateException(
                    "Production startup aborted: JWK_MASTER_KEY must be overridden with a >=32-character secret");
        }
        if ("fuzzstar_dev_password".equals(env.getProperty("spring.datasource.password"))) {
            throw new IllegalStateException(
                    "Production startup aborted: DB_PASSWORD must be overridden from the development default");
        }
        if ("fuzzstar_secret_key".equals(env.getProperty("fuzzstar.bootstrap.s3.secret-key"))) {
            throw new IllegalStateException(
                    "Production startup aborted: S3_SECRET_KEY must be overridden from the development default");
        }
    }
}

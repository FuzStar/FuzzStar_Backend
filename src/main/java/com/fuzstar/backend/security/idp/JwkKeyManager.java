package com.fuzstar.backend.security.idp;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.configcenter.DynamicConfigService;
import com.fuzstar.backend.security.idp.mapper.IdpJwkKeyMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Manages ES256/RS256 signing keys encrypted at rest with AES-256-GCM.
 * Provides a shared JWKSource for both the JWT service and Spring Authorization Server (OAuth 2.1 / OIDC).
 */
@Service
public class JwkKeyManager implements JWKSource<SecurityContext> {
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger log = LoggerFactory.getLogger(JwkKeyManager.class);

    private final IdpJwkKeyMapper jwkMapper;
    private final DynamicConfigService configService;
    private final SecretKeySpec masterKey;
    private final SecretKeySpec previousMasterKey;

    private volatile JWK activeSigningKey;
    private volatile Map<String, JWK> verificationKeys = Map.of();

    public JwkKeyManager(IdpJwkKeyMapper jwkMapper,
                         DynamicConfigService configService,
                         BootstrapProperties props) {
        this.jwkMapper = jwkMapper;
        this.configService = configService;
        this.masterKey = deriveAesKey(props.getJwkMasterKey());
        String prev = props.getJwkMasterPreviousKey();
        this.previousMasterKey = (prev == null || prev.isBlank()) ? null : deriveAesKey(prev);
    }

    public synchronized JWK getActiveSigningKey() {
        ensureLoaded();
        return activeSigningKey;
    }

    public JWK getVerificationKey(String kid) {
        ensureLoaded();
        return verificationKeys.get(kid);
    }

    public JWKSet getPublicJwkSet() {
        ensureLoaded();
        List<JWK> pubs = verificationKeys.values().stream()
                .map(JWK::toPublicJWK)
                .toList();
        return new JWKSet(pubs);
    }

    @Override
    public List<JWK> get(JWKSelector jwkSelector, SecurityContext context) {
        ensureLoaded();
        JWKSet set = new JWKSet(new ArrayList<>(verificationKeys.values()));
        return jwkSelector.select(set);
    }

    @Transactional
    public synchronized JWK rotateKey() {
        String alg = configService.getString("auth.jwt.algorithm").toUpperCase(Locale.ROOT);
        JWK newKey = generateJwk(alg);
        OffsetDateTime now = OffsetDateTime.now();

        List<IdpJwkKey> actives = jwkMapper.selectList(new LambdaQueryWrapper<IdpJwkKey>()
                .eq(IdpJwkKey::getStatus, "ACTIVE"));
        for (IdpJwkKey old : actives) {
            old.setStatus("GRACE");
            old.setRotatedAt(now);
            jwkMapper.updateById(old);
        }

        IdpJwkKey record = new IdpJwkKey();
        record.setKid(newKey.getKeyID());
        record.setAlgorithm(alg);
        record.setPublicJwk(newKey.toPublicJWK().toJSONString());
        record.setEncryptedPrivateJwk(encrypt(newKey.toJSONString()));
        record.setStatus("ACTIVE");
        record.setCreatedAt(now);
        jwkMapper.insert(record);

        reload();
        return newKey;
    }

    @Scheduled(cron = "0 0 3 * * *")
    @SchedulerLock(name = "jwkAutoRotationJob", lockAtMostFor = "PT5M")
    @Transactional
    public synchronized void autoRotateAndRetireKeys() {
        int rotationDays = configService.getInt("auth.jwk.rotation_days");
        int graceDays = configService.getInt("auth.jwk.grace_days");
        OffsetDateTime now = OffsetDateTime.now();

        IdpJwkKey active = jwkMapper.selectOne(new LambdaQueryWrapper<IdpJwkKey>()
                .eq(IdpJwkKey::getStatus, "ACTIVE")
                .orderByDesc(IdpJwkKey::getCreatedAt)
                .last("LIMIT 1"));
        if (active == null || active.getCreatedAt().plusDays(rotationDays).isBefore(now)) {
            rotateKey();
        }

        List<IdpJwkKey> graces = jwkMapper.selectList(new LambdaQueryWrapper<IdpJwkKey>()
                .eq(IdpJwkKey::getStatus, "GRACE"));
        boolean changed = false;
        for (IdpJwkKey g : graces) {
            if (g.getRotatedAt() != null && g.getRotatedAt().plusDays(graceDays).isBefore(now)) {
                g.setStatus("RETIRED");
                jwkMapper.updateById(g);
                changed = true;
            }
        }
        if (changed) {
            reload();
        }
    }

    public synchronized void reload() {
        List<IdpJwkKey> rows = jwkMapper.selectList(new LambdaQueryWrapper<IdpJwkKey>()
                .in(IdpJwkKey::getStatus, List.of("ACTIVE", "GRACE"))
                .orderByDesc(IdpJwkKey::getCreatedAt));
        if (rows.isEmpty()) {
            rotateKey();
            return;
        }
        Map<String, JWK> map = new LinkedHashMap<>();
        JWK active = null;
        for (IdpJwkKey row : rows) {
            try {
                String plaintext;
                boolean decryptedWithPrevious = false;
                try {
                    plaintext = decryptWith(masterKey, row.getEncryptedPrivateJwk());
                } catch (Exception primaryFailure) {
                    if (previousMasterKey == null) {
                        throw primaryFailure;
                    }
                    plaintext = decryptWith(previousMasterKey, row.getEncryptedPrivateJwk());
                    decryptedWithPrevious = true;
                }
                if (decryptedWithPrevious) {
                    // Transparently re-encrypt with the current master key during rotation.
                    try {
                        row.setEncryptedPrivateJwk(encrypt(plaintext));
                        jwkMapper.updateById(row);
                    } catch (Exception reencryptFailure) {
                        log.warn("Failed to re-encrypt JWK kid={} with current master key: {}",
                                row.getKid(), reencryptFailure.getMessage());
                    }
                }
                JWK parsed = JWK.parse(plaintext);
                map.put(row.getKid(), parsed);
                if ("ACTIVE".equals(row.getStatus()) && active == null) {
                    active = parsed;
                }
            } catch (Exception e) {
                throw new IllegalStateException("Failed to decrypt JWK kid=" + row.getKid(), e);
            }
        }
        if (active == null) {
            rotateKey();
            return;
        }
        this.activeSigningKey = active;
        this.verificationKeys = Collections.unmodifiableMap(map);
    }

    private void ensureLoaded() {
        if (activeSigningKey == null || verificationKeys.isEmpty()) {
            reload();
        }
    }

    private JWK generateJwk(String alg) {
        String kid = "fs-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        try {
            if ("RS256".equals(alg)) {
                return new RSAKeyGenerator(2048)
                        .keyUse(KeyUse.SIGNATURE)
                        .algorithm(JWSAlgorithm.RS256)
                        .keyID(kid)
                        .generate();
            }
            return new ECKeyGenerator(Curve.P_256)
                    .keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.ES256)
                    .keyID(kid)
                    .generate();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate JWK for alg=" + alg, e);
        }
    }

    private SecretKeySpec deriveAesKey(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(keyBytes, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to derive master AES key", e);
        }
    }

    private String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_LEN];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ct, 0, combined, iv.length, ct.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("JWK encryption failed", e);
        }
    }

    private String decryptWith(SecretKeySpec key, String encoded) {
        try {
            byte[] combined = Base64.getDecoder().decode(encoded);
            if (combined.length < GCM_IV_LEN + GCM_TAG_BITS / 8) {
                throw new IllegalArgumentException("Ciphertext too short");
            }
            byte[] iv = Arrays.copyOfRange(combined, 0, GCM_IV_LEN);
            byte[] ct = Arrays.copyOfRange(combined, GCM_IV_LEN, combined.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("JWK decryption failed", e);
        }
    }
}

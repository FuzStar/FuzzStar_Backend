package com.fuzstar.backend.common.security;

import com.fuzstar.backend.config.BootstrapProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * AES-256-GCM field-level PII encryption with decrypt-only previous key rotation support,
 * HMAC-SHA256 blind indexing for lookup/deduplication, and log/response redaction helpers.
 */
@Component
public class PiiProtectionService {
    private static final String PREFIX = "pii:v1:";
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec primaryKey;
    private final SecretKeySpec previousKey;
    private final SecretKeySpec blindIndexKey;

    @Autowired
    public PiiProtectionService(
            BootstrapProperties props,
            @Value("${fuzzstar.security.cookie-encryption-key:}") String cookieKey,
            @Value("${fuzzstar.security.cookie-encryption-previous-key:}") String previousCookieKey) {
        this(
                firstNonBlank(cookieKey, props.getJwkMasterKey()),
                firstNonBlank(previousCookieKey, props.getJwkMasterPreviousKey())
        );
    }

    public PiiProtectionService(String primarySecret, String previousSecret) {
        if (primarySecret == null || primarySecret.isBlank()) {
            throw new IllegalArgumentException("PII protection primary secret must not be blank");
        }
        this.primaryKey = deriveAesKey(primarySecret);
        this.previousKey = (previousSecret == null || previousSecret.isBlank()) ? null : deriveAesKey(previousSecret);
        this.blindIndexKey = new SecretKeySpec(sha256("blind:" + primarySecret), "HmacSHA256");
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) {
            return plaintext;
        }
        try {
            byte[] iv = new byte[IV_LEN];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, primaryKey, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] packed = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(ct, 0, packed, iv.length, ct.length);
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(packed);
        } catch (Exception e) {
            throw new IllegalStateException("PII encryption failed", e);
        }
    }

    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isEmpty() || !ciphertext.startsWith(PREFIX)) {
            return ciphertext;
        }
        byte[] packed;
        try {
            packed = Base64.getUrlDecoder().decode(ciphertext.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Corrupt PII ciphertext", e);
        }
        if (packed.length <= IV_LEN) {
            throw new IllegalStateException("Corrupt PII ciphertext");
        }
        try {
            return tryDecrypt(packed, primaryKey);
        } catch (Exception primaryFailure) {
            if (previousKey != null) {
                try {
                    return tryDecrypt(packed, previousKey);
                } catch (Exception ignored) {
                    // fall through to throw primary failure
                }
            }
            throw new IllegalStateException("PII decryption failed", primaryFailure);
        }
    }

    public String blindIndex(String normalizedValue) {
        if (normalizedValue == null || normalizedValue.isBlank()) {
            return "";
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(blindIndexKey);
            byte[] digest = mac.doFinal(normalizedValue.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Blind index calculation failed", e);
        }
    }

    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "";
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        String local = email.substring(0, at);
        String domain = email.substring(at);
        if (local.length() == 1) {
            return local + "***" + domain;
        }
        return local.charAt(0) + "***" + local.charAt(local.length() - 1) + domain;
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return "";
        }
        String clean = phone.trim();
        if (clean.length() <= 4) {
            return "****";
        }
        if (clean.length() <= 7) {
            return clean.substring(0, 2) + "***" + clean.substring(clean.length() - 2);
        }
        return clean.substring(0, 3) + "****" + clean.substring(clean.length() - 4);
    }

    public static String maskIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return "";
        }
        String trimmed = ip.trim();
        if (trimmed.contains(":")) {
            String[] parts = trimmed.split(":");
            if (parts.length <= 2) {
                return "::";
            }
            return parts[0] + ":" + parts[1] + ":****";
        }
        String[] octets = trimmed.split("\\.");
        if (octets.length == 4) {
            return octets[0] + "." + octets[1] + "." + octets[2] + ".*";
        }
        return "***";
    }

    private static String tryDecrypt(byte[] packed, SecretKeySpec key) throws Exception {
        byte[] iv = new byte[IV_LEN];
        byte[] ct = new byte[packed.length - IV_LEN];
        System.arraycopy(packed, 0, iv, 0, IV_LEN);
        System.arraycopy(packed, IV_LEN, ct, 0, ct.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
        return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
    }

    private static SecretKeySpec deriveAesKey(String secret) {
        return new SecretKeySpec(sha256("enc:" + secret), "AES");
    }

    private static byte[] sha256(String input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a;
        }
        return b;
    }
}

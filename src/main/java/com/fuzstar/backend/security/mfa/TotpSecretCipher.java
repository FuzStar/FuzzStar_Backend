package com.fuzstar.backend.security.mfa;

import com.fuzstar.backend.config.BootstrapProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AES-256-GCM at-rest encryption for TOTP Base32 secrets, domain-separated from JWK master key.
 * Transparently decrypts legacy plaintext secrets when migrating existing rows.
 */
@Component
public class TotpSecretCipher {
    static final String PREFIX = "enc:v1.";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final byte[] AAD = "fuzzstar-totp-secret-v1".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;
    private final SecretKeySpec previousKey;

    public TotpSecretCipher(BootstrapProperties bootstrapProperties) {
        String material = bootstrapProperties.getJwkMasterKey();
        if (material == null || material.isBlank()) {
            throw new IllegalStateException("JWK master key is required to derive TOTP encryption key");
        }
        this.key = deriveKey(material);
        String prev = bootstrapProperties.getJwkMasterPreviousKey();
        this.previousKey = (prev == null || prev.isBlank()) ? null : deriveKey(prev);
    }

    private static SecretKeySpec deriveKey(String material) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] derived = md.digest(("fuzzstar-totp-key-v1\0" + material).getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(derived, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to derive TOTP encryption key", e);
        }
    }

    public String encrypt(String plaintextSecret) {
        if (plaintextSecret == null || plaintextSecret.isBlank()) {
            throw new IllegalArgumentException("TOTP secret must not be empty");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] ct = cipher.doFinal(plaintextSecret.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ct, 0, combined, iv.length, ct.length);
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt TOTP secret", e);
        }
    }

    public String decrypt(String stored) {
        if (stored == null || stored.isBlank()) {
            return "";
        }
        if (!stored.startsWith(PREFIX)) {
            return stored; // legacy plaintext compatibility
        }
        try {
            byte[] combined = Base64.getUrlDecoder().decode(stored.substring(PREFIX.length()));
            byte[] iv = new byte[IV_BYTES];
            byte[] ct = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            System.arraycopy(combined, IV_BYTES, ct, 0, ct.length);
            try {
                return decryptWithKey(key, iv, ct);
            } catch (Exception primaryFailure) {
                if (previousKey != null) {
                    return decryptWithKey(previousKey, iv, ct);
                }
                throw primaryFailure;
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to decrypt TOTP secret", e);
        }
    }

    private String decryptWithKey(SecretKeySpec candidateKey, byte[] iv, byte[] ct) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, candidateKey, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(AAD);
        return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
    }
}

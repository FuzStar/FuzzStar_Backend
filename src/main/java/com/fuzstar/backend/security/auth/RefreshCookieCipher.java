package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.config.SecurityProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Application-layer AES-256-GCM encryption for the refresh-token cookie.
 * Envelope format: v1.<base64url(iv || ciphertext || 16-byte GCM tag)>.
 * The key is domain-separated from the JWK master key even when falling back to it.
 */
@Component
public class RefreshCookieCipher {
    static final String PREFIX = "v1.";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int MAX_ENVELOPE_LENGTH = 4096;
    private static final byte[] AAD = "fuzzstar-refresh-cookie-v1".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;
    private final SecretKeySpec previousKey;

    public RefreshCookieCipher(SecurityProperties securityProperties, BootstrapProperties bootstrapProperties) {
        String material = securityProperties.getCookieEncryptionKey();
        if (material == null || material.isBlank()) {
            material = bootstrapProperties.getJwkMasterKey();
            if (material != null && !material.isBlank()) {
                material = "jwk-fallback\0" + material;
            }
        }
        if (material == null || material.isBlank()) {
            throw new IllegalStateException("Cookie encryption key is not configured");
        }
        this.key = deriveKey(material);
        String prevMaterial = securityProperties.getCookieEncryptionPreviousKey();
        if (prevMaterial == null || prevMaterial.isBlank()) {
            String prevJwk = bootstrapProperties.getJwkMasterPreviousKey();
            prevMaterial = (prevJwk == null || prevJwk.isBlank()) ? null : "jwk-fallback\0" + prevJwk;
        }
        this.previousKey = (prevMaterial == null || prevMaterial.isBlank()) ? null : deriveKey(prevMaterial);
    }

    private static SecretKeySpec deriveKey(String material) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] derived = digest.digest(("fuzzstar-refresh-cookie-key-v1\0" + material)
                    .getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(derived, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to derive cookie encryption key", e);
        }
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            throw new IllegalArgumentException("Cookie plaintext is empty");
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt refresh cookie", e);
        }
    }

    public String decrypt(String envelope) {
        if (envelope == null || envelope.isBlank() || envelope.length() > MAX_ENVELOPE_LENGTH
                || !envelope.startsWith(PREFIX)) {
            throw new IllegalArgumentException("Unsupported or malformed refresh cookie");
        }
        try {
            byte[] combined = Base64.getUrlDecoder().decode(envelope.substring(PREFIX.length()));
            if (combined.length < IV_BYTES + (TAG_BITS / 8)) {
                throw new IllegalArgumentException("Malformed refresh cookie");
            }
            byte[] iv = new byte[IV_BYTES];
            byte[] ciphertext = new byte[combined.length - IV_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_BYTES);
            System.arraycopy(combined, IV_BYTES, ciphertext, 0, ciphertext.length);
            try {
                return decryptWithKey(key, iv, ciphertext);
            } catch (Exception primaryFailure) {
                if (previousKey != null) {
                    return decryptWithKey(previousKey, iv, ciphertext);
                }
                throw primaryFailure;
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Unable to decrypt refresh cookie", e);
        }
    }

    private String decryptWithKey(SecretKeySpec candidateKey, byte[] iv, byte[] ciphertext) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, candidateKey, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(AAD);
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    public String decryptOrNull(String envelope) {
        try {
            return decrypt(envelope);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

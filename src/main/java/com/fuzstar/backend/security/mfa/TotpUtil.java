package com.fuzstar.backend.security.mfa;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

/**
 * RFC 6238 TOTP helper using standard JDK HMAC-SHA1 and Base32 encoding.
 */
public final class TotpUtil {
    private static final char[] BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".toCharArray();
    private static final int[] BASE32_LOOKUP = new int[128];
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TIME_STEP_SECONDS = 30;
    private static final int DIGITS = 6;

    static {
        for (int i = 0; i < BASE32_LOOKUP.length; i++) BASE32_LOOKUP[i] = -1;
        for (int i = 0; i < BASE32_ALPHABET.length; i++) BASE32_LOOKUP[BASE32_ALPHABET[i]] = i;
    }

    private TotpUtil() {}

    public static String generateSecretBase32(int byteLength) {
        byte[] raw = new byte[Math.max(16, byteLength)];
        RANDOM.nextBytes(raw);
        return base32Encode(raw);
    }

    public static String generateCode(String secretBase32, long epochSeconds) {
        byte[] key = base32Decode(secretBase32);
        long counter = epochSeconds / TIME_STEP_SECONDS;
        byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binary % (int) Math.pow(10, DIGITS);
            return String.format("%0" + DIGITS + "d", otp);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate TOTP code", e);
        }
    }

    public static boolean verifyCode(String secretBase32, String code) {
        return verifyCode(secretBase32, code, Instant.now().getEpochSecond(), 1);
    }

    public static boolean verifyCode(String secretBase32, String code, long epochSeconds, int windowSteps) {
        return matchStep(secretBase32, code, epochSeconds, windowSteps) >= 0;
    }

    /**
     * Returns the actual TOTP time-step matched (not simply now/30) or -1 when the code is invalid.
     * Callers use the matched step for replay prevention so a +1/-1 window code cannot be replayed
     * when the wall clock later enters that same step.
     */
    public static long matchStep(String secretBase32, String code, long epochSeconds, int windowSteps) {
        if (secretBase32 == null || secretBase32.isBlank() || code == null || windowSteps < 0 || windowSteps > 2) {
            return -1;
        }
        String clean = code.trim();
        if (!clean.matches("^\\d{6}$")) {
            return -1;
        }
        byte[] provided = clean.getBytes(StandardCharsets.UTF_8);
        long matchedStep = -1;
        for (int i = -windowSteps; i <= windowSteps; i++) {
            long step = Math.floorDiv(epochSeconds, TIME_STEP_SECONDS) + i;
            String candidate = generateCode(secretBase32, step * TIME_STEP_SECONDS);
            if (MessageDigest.isEqual(provided, candidate.getBytes(StandardCharsets.UTF_8))) {
                matchedStep = step;
            }
        }
        return matchedStep;
    }

    public static String buildOtpAuthUri(String issuer, String accountLabel, String secretBase32) {
        String encIssuer = urlEncode(issuer == null || issuer.isBlank() ? "FuzzStar" : issuer);
        String encAccount = urlEncode(accountLabel == null ? "user" : accountLabel);
        return "otpauth://totp/" + encIssuer + ":" + encAccount
                + "?secret=" + secretBase32
                + "&issuer=" + encIssuer
                + "&digits=" + DIGITS
                + "&period=" + TIME_STEP_SECONDS;
    }

    public static String base32Encode(byte[] bytes) {
        StringBuilder sb = new StringBuilder((bytes.length * 8 + 4) / 5);
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : bytes) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                sb.append(BASE32_ALPHABET[(buffer >> (bitsLeft - 5)) & 0x1F]);
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_ALPHABET[(buffer << (5 - bitsLeft)) & 0x1F]);
        }
        return sb.toString();
    }

    public static byte[] base32Decode(String base32) {
        String clean = base32.trim().replace("=", "").replace(" ", "").toUpperCase(Locale.ROOT);
        int totalBits = clean.length() * 5;
        byte[] out = new byte[totalBits / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int idx = 0;
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            int val = (c < BASE32_LOOKUP.length) ? BASE32_LOOKUP[c] : -1;
            if (val < 0) {
                throw new IllegalArgumentException("Invalid Base32 character: " + c);
            }
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                out[idx++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
                bitsLeft -= 8;
            }
        }
        return out;
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}

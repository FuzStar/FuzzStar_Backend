package com.fuzstar.backend.security.auth;

import com.fuzstar.backend.config.BootstrapProperties;
import com.fuzstar.backend.config.SecurityProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefreshCookieCipherTest {

    private RefreshCookieCipher cipher(String key) {
        SecurityProperties sec = new SecurityProperties();
        sec.setCookieEncryptionKey(key);
        return new RefreshCookieCipher(sec, new BootstrapProperties());
    }

    @Test
    void encryptDecryptRoundTripUsesVersionedAesGcmEnvelope() {
        RefreshCookieCipher c = cipher("unit-test-cookie-key-material-0123456789");
        String a = c.encrypt("raw-refresh-token-value");
        String b = c.encrypt("raw-refresh-token-value");
        assertThat(a).startsWith("v1.").doesNotContain("raw-refresh-token-value").isNotEqualTo(b);
        assertThat(c.decrypt(a)).isEqualTo("raw-refresh-token-value");
        assertThat(c.decrypt(b)).isEqualTo("raw-refresh-token-value");
    }

    @Test
    void tamperingOrWrongKeyIsRejected() {
        RefreshCookieCipher c = cipher("unit-test-cookie-key-material-0123456789");
        String envelope = c.encrypt("raw-refresh-token-value");
        int idx = 8;
        char repl = envelope.charAt(idx) == 'A' ? 'B' : 'A';
        String tampered = envelope.substring(0, idx) + repl + envelope.substring(idx + 1);
        assertThat(c.decryptOrNull(tampered)).isNull();
        assertThatThrownBy(() -> c.decrypt(tampered)).isInstanceOf(IllegalArgumentException.class);
        assertThat(c.decryptOrNull("plain-legacy-token")).isNull();
        assertThatThrownBy(() -> cipher("another-key-material").decrypt(envelope))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fallsBackToDomainSeparatedJwkMasterKeyWhenDedicatedKeyIsBlank() {
        BootstrapProperties boot = new BootstrapProperties();
        boot.setJwkMasterKey("shared-master-key-material");
        RefreshCookieCipher c = new RefreshCookieCipher(new SecurityProperties(), boot);
        String envelope = c.encrypt("token");
        assertThat(c.decrypt(envelope)).isEqualTo("token");
        SecurityProperties explicit = new SecurityProperties();
        explicit.setCookieEncryptionKey("shared-master-key-material");
        assertThatThrownBy(() -> new RefreshCookieCipher(explicit, new BootstrapProperties()).decrypt(envelope))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

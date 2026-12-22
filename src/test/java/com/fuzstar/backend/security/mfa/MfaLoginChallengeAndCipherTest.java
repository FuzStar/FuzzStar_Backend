package com.fuzstar.backend.security.mfa;

import com.fuzstar.backend.config.BootstrapProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MfaLoginChallengeAndCipherTest {

    @Test
    void totpSecretCipherShouldRoundTripAndSupportLegacyPlaintext() {
        BootstrapProperties props = new BootstrapProperties();
        props.setJwkMasterKey("test-master-key-for-totp-cipher-32bytes!");
        TotpSecretCipher cipher = new TotpSecretCipher(props);

        String secret = "JBSWY3DPEHPK3PXP";
        String enc = cipher.encrypt(secret);
        assertThat(enc).startsWith("enc:v1.").doesNotContain(secret);
        assertThat(cipher.decrypt(enc)).isEqualTo(secret);
        // Legacy plaintext passes through transparently
        assertThat(cipher.decrypt(secret)).isEqualTo(secret);
    }
}

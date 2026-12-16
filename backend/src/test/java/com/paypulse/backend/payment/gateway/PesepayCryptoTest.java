package com.paypulse.backend.payment.gateway;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PesepayCryptoTest {

    private static final String KEY_32 = "0123456789abcdef0123456789abcdef";

    @Test
    void encryptAndDecryptRoundTripsPlaintextJson() {
        String json = "{\"amountDetails\":{\"amount\":25.50,\"currencyCode\":\"USD\"},\"merchantReference\":\"PP-123\"}";
        String encrypted = PesepayCrypto.encrypt(json, KEY_32);

        assertThat(encrypted).isNotBlank().isNotEqualTo(json);
        assertThat(PesepayCrypto.decrypt(encrypted, KEY_32)).isEqualTo(json);
    }

    @Test
    void rejectsNon32ByteEncryptionKey() {
        assertThatThrownBy(() -> PesepayCrypto.encrypt("{}", "too-short"))
                .isInstanceOf(IllegalStateException.class);
    }
}

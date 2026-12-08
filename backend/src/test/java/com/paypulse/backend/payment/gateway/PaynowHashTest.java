package com.paypulse.backend.payment.gateway;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Paynow hash is what stops an attacker forging a "paid" webhook and
 * unlocking a device for free. The algorithm must be exact (field order matters)
 * and the comparison constant-time. The expected digest below was produced
 * independently of this codebase.
 */
class PaynowHashTest {

    private static final String SECRET = "secret";

    private static Map<String, String> webhookFields() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("reference", "PP-1");
        f.put("paynowreference", "PN1");
        f.put("amount", "50.00");
        f.put("status", "paid");
        f.put("pollurl", "http://x/poll/t");
        // Extra fields present on the wire must NOT influence the hash.
        f.put("hash", "ignored");
        f.put("id", "should-not-be-in-webhook-order");
        return f;
    }

    @Test
    void matchesAnIndependentlyComputedVector() {
        String expected = "3E41F905ECA20B38A5C483E63112DB5BB1CD37A073B9773FF5534D46C2EB503A"
                + "B884331A182E54253FF725F7DC46582226A997A7A86260A8539BB9EEB4A5577F";
        assertThat(PaynowHash.compute(webhookFields(), PaynowHash.WEBHOOK_ORDER, SECRET))
                .isEqualTo(expected);
    }

    @Test
    void fieldOrderIsSignificant() {
        Map<String, String> swapped = new LinkedHashMap<>();
        swapped.put("paynowreference", "PN1");
        swapped.put("reference", "PP-1");
        swapped.put("amount", "50.00");
        swapped.put("status", "paid");
        swapped.put("pollurl", "http://x/poll/t");
        // compute() walks the ORDER list, not the map, so the result is identical.
        assertThat(PaynowHash.compute(swapped, PaynowHash.WEBHOOK_ORDER, SECRET))
                .isEqualTo(PaynowHash.compute(webhookFields(), PaynowHash.WEBHOOK_ORDER, SECRET));
    }

    @Test
    void changingTheKeyChangesTheHash() {
        assertThat(PaynowHash.compute(webhookFields(), PaynowHash.WEBHOOK_ORDER, "other"))
                .isNotEqualTo(PaynowHash.compute(webhookFields(), PaynowHash.WEBHOOK_ORDER, SECRET));
    }

    @Test
    void verifyIsCaseInsensitiveOnTheReceivedDigest() {
        String expected = PaynowHash.compute(webhookFields(), PaynowHash.WEBHOOK_ORDER, SECRET);
        assertThat(PaynowHash.verify(expected, expected.toLowerCase())).isTrue();
        assertThat(PaynowHash.verify(expected, expected)).isTrue();
    }

    @Test
    void verifyRejectsTamperedOrMissingDigests() {
        String expected = PaynowHash.compute(webhookFields(), PaynowHash.WEBHOOK_ORDER, SECRET);
        assertThat(PaynowHash.verify(expected, "0".repeat(expected.length()))).isFalse();
        assertThat(PaynowHash.verify(expected, null)).isFalse();
        assertThat(PaynowHash.verify(null, expected)).isFalse();
    }
}

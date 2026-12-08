package com.paypulse.backend.payment.gateway;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * Paynow request/webhook hash.
 *
 * <p>Paynow authenticates messages with a SHA-512 hash, not a signature: the
 * values of the message fields are concatenated (in the documented field order),
 * the integration key is appended, and the whole string is hashed. The result is
 * the upper-case hex digest and travels in the {@code hash} field.
 *
 * <p>Verification uses {@link MessageDigest#isEqual} (constant-time) so a
 * forged hash cannot be discovered byte-by-byte through timing.
 */
public final class PaynowHash {

    /** Field order for an outbound initiation request (excluding {@code hash} itself). */
    public static final List<String> INITIATE_ORDER =
            List.of("id", "reference", "amount", "additionalinfo", "authemail", "status", "returnurl", "resulturl");

    /** Field order for an inbound webhook / poll response (excluding {@code hash}). */
    public static final List<String> WEBHOOK_ORDER =
            List.of("reference", "paynowreference", "amount", "status", "pollurl");

    private PaynowHash() {
    }

    public static String compute(Map<String, String> fields, List<String> orderedKeys, String integrationKey) {
        StringBuilder sb = new StringBuilder();
        for (String key : orderedKeys) {
            String value = fields.get(key);
            if (value != null) {
                sb.append(value);
            }
        }
        sb.append(integrationKey == null ? "" : integrationKey);
        return sha512UpperHex(sb.toString());
    }

    public static boolean verify(String expected, String received) {
        if (expected == null || received == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                received.toUpperCase().getBytes(StandardCharsets.UTF_8));
    }

    private static String sha512UpperHex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-512")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).toUpperCase();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-512 unavailable", e);
        }
    }
}

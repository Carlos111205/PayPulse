package com.paypulse.backend.common.crypto;

import com.paypulse.backend.common.config.PayPulseProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Envelope encryption for customer PII (national ID) and a deterministic HMAC
 * blind index for equality lookups.
 *
 * <p>The national ID is stored as AES-GCM ciphertext ({@code base64(iv||ct)}),
 * never in the clear. Because AES-GCM ciphertext is non-deterministic, equality
 * searches use a separate keyed HMAC-SHA256 "blind index" over the normalised
 * value — the same input always yields the same index, and the index leaks
 * nothing without the key.
 */
@Component
public class PiiCrypto {

    private static final Logger log = LoggerFactory.getLogger(PiiCrypto.class);
    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;

    private final PayPulseProperties properties;
    private final SecureRandom random = new SecureRandom();

    private SecretKey dataKey;
    private SecretKey indexKey;

    public PiiCrypto(PayPulseProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() {
        String kek = properties.crypto().piiKekBase64();
        String indexKeyB64 = properties.crypto().blindIndexKeyBase64();

        if (kek != null && !kek.isBlank()) {
            this.dataKey = new SecretKeySpec(Base64.getDecoder().decode(kek.trim()), "AES");
            ensureAesLength(dataKey.getEncoded());
        } else {
            this.dataKey = randomAesKey();
            log.warn("No paypulse.crypto.pii-kek-base64 configured — generated an EPHEMERAL AES key. "
                    + "PII encrypted with it is unrecoverable after restart. Never use this in production.");
        }

        if (indexKeyB64 != null && !indexKeyB64.isBlank()) {
            this.indexKey = new SecretKeySpec(Base64.getDecoder().decode(indexKeyB64.trim()), "HmacSHA256");
        } else {
            // Derive a distinct index key from the data key so a single configured
            // secret still yields two independent keys.
            this.indexKey = new SecretKeySpec(Hashing.sha256Hex(dataKey.getEncoded()).getBytes(StandardCharsets.UTF_8),
                    "HmacSHA256");
            log.warn("No paypulse.crypto.blind-index-key-base64 configured — derived one from the PII key.");
        }
    }

    /** Encrypt plaintext to {@code base64(iv || ciphertext+tag)}. */
    public String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, dataKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + ct.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ct, 0, out, iv.length, ct.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("PII encryption failed", e);
        }
    }

    /** Decrypt a value produced by {@link #encrypt(String)}. */
    public String decrypt(String encrypted) {
        try {
            byte[] all = Base64.getDecoder().decode(encrypted);
            byte[] iv = new byte[GCM_IV_LENGTH];
            System.arraycopy(all, 0, iv, 0, GCM_IV_LENGTH);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, dataKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] pt = cipher.doFinal(all, GCM_IV_LENGTH, all.length - GCM_IV_LENGTH);
            return new String(pt, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("PII decryption failed", e);
        }
    }

    /** Deterministic, keyed index for equality search over normalised values. */
    public String blindIndex(String normalisedValue) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(indexKey);
            byte[] digest = mac.doFinal(normalisedValue.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException("Blind index computation failed", e);
        }
    }

    private SecretKey randomAesKey() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return new SecretKeySpec(bytes, "AES");
    }

    private static void ensureAesLength(byte[] key) {
        int len = key.length;
        if (len != 16 && len != 24 && len != 32) {
            throw new IllegalStateException("PII key must be 16, 24 or 32 bytes (AES); got " + len);
        }
    }
}

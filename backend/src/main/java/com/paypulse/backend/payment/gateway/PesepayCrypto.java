package com.paypulse.backend.payment.gateway;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * AES-256-CBC payload encryption for Pesepay API v2.
 *
 * <p>Pesepay uses the 32-character encryption key as the AES-256 key and the
 * first 16 characters of that same key as the CBC initialization vector (IV),
 * PKCS5/PKCS7 padded and Base64-encoded.
 */
public final class PesepayCrypto {

    private static final String TRANSFORMATION = "AES/CBC/PKCS5Padding";

    private PesepayCrypto() {
    }

    public static String encrypt(String plaintextJson, String encryptionKey) {
        validateKey(encryptionKey);
        try {
            byte[] keyBytes = encryptionKey.getBytes(StandardCharsets.UTF_8);
            byte[] ivBytes = encryptionKey.substring(0, 16).getBytes(StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(ivBytes));
            byte[] encrypted = cipher.doFinal(plaintextJson.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            throw new IllegalStateException("Pesepay payload encryption failed", e);
        }
    }

    public static String decrypt(String base64Payload, String encryptionKey) {
        validateKey(encryptionKey);
        if (base64Payload == null || base64Payload.isBlank()) {
            throw new IllegalArgumentException("Pesepay response payload is empty");
        }
        try {
            byte[] keyBytes = encryptionKey.getBytes(StandardCharsets.UTF_8);
            byte[] ivBytes = encryptionKey.substring(0, 16).getBytes(StandardCharsets.UTF_8);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new IvParameterSpec(ivBytes));
            byte[] decoded = Base64.getDecoder().decode(base64Payload.trim());
            byte[] decrypted = cipher.doFinal(decoded);
            return new String(decrypted, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("Pesepay payload decryption failed", e);
        }
    }

    public static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static void validateKey(String encryptionKey) {
        if (encryptionKey == null || encryptionKey.getBytes(StandardCharsets.UTF_8).length != 32) {
            throw new IllegalStateException("Pesepay encryption key must be 32 UTF-8 bytes");
        }
    }
}

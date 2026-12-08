package com.paypulse.backend.common.crypto;

import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Minimal PEM (de)serialisation helpers for PKCS#8 private keys and X.509
 * public keys — enough to load the server signing keypair without pulling in a
 * heavyweight PEM library.
 */
public final class PemUtil {

    private PemUtil() {
    }

    public static PrivateKey readPrivateKey(String pem, String algorithm) {
        try {
            byte[] der = decodeBody(pem, "PRIVATE KEY", "EC PRIVATE KEY");
            KeyFactory kf = KeyFactory.getInstance(algorithm);
            return kf.generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read private key PEM for " + algorithm, e);
        }
    }

    public static PublicKey readPublicKey(String pem, String algorithm) {
        try {
            byte[] der = decodeBody(pem, "PUBLIC KEY");
            KeyFactory kf = KeyFactory.getInstance(algorithm);
            return kf.generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read public key PEM for " + algorithm, e);
        }
    }

    public static String toPem(PublicKey key) {
        return toPem("PUBLIC KEY", key.getEncoded());
    }

    public static String toPem(PrivateKey key) {
        return toPem("PRIVATE KEY", key.getEncoded());
    }

    private static String toPem(String label, byte[] der) {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        return "-----BEGIN " + label + "-----\n" + body + "\n-----END " + label + "-----\n";
    }

    private static byte[] decodeBody(String pem, String... labels) {
        if (pem == null) {
            throw new IllegalArgumentException("PEM is null");
        }
        String body = pem;
        for (String label : labels) {
            String begin = "-----BEGIN " + label + "-----";
            String end = "-----END " + label + "-----";
            int b = body.indexOf(begin);
            if (b >= 0) {
                int e = body.indexOf(end);
                body = body.substring(b + begin.length(), e);
                break;
            }
        }
        body = body.replaceAll("\\s", "");
        return Base64.getDecoder().decode(body);
    }
}

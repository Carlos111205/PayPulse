package com.paypulse.backend.common.crypto;

import com.paypulse.backend.common.config.PayPulseProperties;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Signs and verifies server→device payloads with ECDSA P-256 (secp256r1).
 *
 * <p>Every signed artefact (command envelope, policy lease) carries a {@code kid}
 * so the DPC can select the right pinned public key during key rotation. The DPC
 * ships the <em>current</em> and <em>next</em> public keys; {@link #publicKeysPem()}
 * exposes them for embedding/refresh.
 *
 * <p>Key sources, in order of preference:
 * <ol>
 *   <li>{@code paypulse.signing.private-key-path} — PKCS#8 EC private key; and
 *       {@code paypulse.signing.public-keys-path} — one or more X.509 public keys.</li>
 *   <li>If only the private key is present, its matching public key is read from
 *       an embedded {@code PUBLIC KEY} block in the same file when available.</li>
 *   <li>Otherwise (dev/CI) an ephemeral in-memory keypair is generated and a
 *       warning is logged. Never use this in production.</li>
 * </ol>
 */
@Service
public class ServerSigningService {

    private static final Logger log = LoggerFactory.getLogger(ServerSigningService.class);
    private static final String ALGORITHM = "EC";
    private static final String SIGNATURE_ALG = "SHA256withECDSA";
    private static final String CURVE = "secp256r1";

    private final PayPulseProperties properties;

    private PrivateKey privateKey;
    private final Map<String, PublicKey> publicKeysByKid = new LinkedHashMap<>();
    private String currentKid;

    public ServerSigningService(PayPulseProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void init() {
        PayPulseProperties.Signing cfg = properties.signing();
        this.currentKid = cfg.kid();
        try {
            Path priv = Path.of(cfg.privateKeyPath());
            Path pub = Path.of(cfg.publicKeysPath());

            if (Files.exists(priv)) {
                String privPem = Files.readString(priv);
                this.privateKey = PemUtil.readPrivateKey(privPem, ALGORITHM);
                log.info("Loaded server signing private key (kid={})", currentKid);
                if (privPem.contains("-----BEGIN PUBLIC KEY-----")) {
                    publicKeysByKid.put(currentKid, PemUtil.readPublicKey(privPem, ALGORITHM));
                }
            } else {
                KeyPair kp = generate();
                this.privateKey = kp.getPrivate();
                publicKeysByKid.put(currentKid, kp.getPublic());
                log.warn("No server signing key at {} — generated an EPHEMERAL key (kid={}). "
                        + "Do NOT use this in production.", cfg.privateKeyPath(), currentKid);
                return;
            }

            if (Files.exists(pub)) {
                loadPublicKeys(Files.readString(pub));
            }
            if (!publicKeysByKid.containsKey(currentKid)) {
                log.warn("No public key available for kid={}; signature verification of own "
                        + "artefacts will be disabled in-process.", currentKid);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialise ServerSigningService", e);
        }
    }

    /** Sign raw bytes; returns the base64 (standard, unwrapped) signature. */
    public String sign(byte[] payload) {
        try {
            Signature s = Signature.getInstance(SIGNATURE_ALG);
            s.initSign(privateKey);
            s.update(payload);
            return Base64.getEncoder().encodeToString(s.sign());
        } catch (Exception e) {
            throw new IllegalStateException("Signing failed", e);
        }
    }

    public String sign(String payload) {
        return sign(payload.getBytes(StandardCharsets.UTF_8));
    }

    /** Verify a base64 signature against the public key registered for {@code kid}. */
    public boolean verify(String kid, byte[] payload, String base64Signature) {
        PublicKey key = publicKeysByKid.get(kid);
        if (key == null) {
            log.warn("No public key registered for kid={}", kid);
            return false;
        }
        try {
            Signature s = Signature.getInstance(SIGNATURE_ALG);
            s.initVerify(key);
            s.update(payload);
            return s.verify(Base64.getDecoder().decode(base64Signature));
        } catch (Exception e) {
            log.warn("Signature verification error for kid={}: {}", kid, e.getMessage());
            return false;
        }
    }

    public String currentKid() {
        return currentKid;
    }

    /** Public keys by kid as PEM, suitable for pinning in the DPC. */
    public Map<String, String> publicKeysPem() {
        Map<String, String> out = new LinkedHashMap<>();
        publicKeysByKid.forEach((kid, key) -> out.put(kid, PemUtil.toPem(key)));
        return out;
    }

    private void loadPublicKeys(String concatenatedPem) {
        String[] blocks = concatenatedPem.split("(?=-----BEGIN PUBLIC KEY-----)");
        int i = 0;
        for (String block : blocks) {
            if (block.isBlank()) {
                continue;
            }
            PublicKey key = PemUtil.readPublicKey(block, ALGORITHM);
            String kid = i == 0 ? currentKid : currentKid + "-next" + (i > 1 ? i : "");
            publicKeysByKid.put(kid, key);
            i++;
        }
    }

    private static KeyPair generate() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance(ALGORITHM);
        g.initialize(new ECGenParameterSpec(CURVE));
        return g.generateKeyPair();
    }
}

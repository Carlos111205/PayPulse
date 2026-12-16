package com.paypulse.backend.security;

import com.paypulse.backend.common.config.PayPulseProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

/**
 * Issues and verifies short-lived HS256 JWT access tokens for the staff-facing
 * APIs (admin/agent apps). Devices do NOT use these tokens — they authenticate
 * with their hardware-backed enrollment identity (see the device security
 * chain), so the symmetric key here only ever protects human operators.
 *
 * <p>The signing key is a base64-encoded secret from
 * {@code paypulse.jwt.signing-key-base64}. If it is absent (local dev) a random
 * 256-bit key is generated and a prominent warning is logged; tokens issued
 * then remain valid for the lifetime of the process only.
 */
@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private static final String CLAIM_ROLE = "role";
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_NAME = "name";

    private final PayPulseProperties properties;
    private final Clock clock;

    private SecretKey key;

    public JwtService(PayPulseProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    @PostConstruct
    void init() {
        String configured = properties.jwt().signingKeyBase64();
        if (configured != null && !configured.isBlank()) {
            byte[] bytes = Base64.getDecoder().decode(configured.trim());
            if (bytes.length < 32) {
                throw new IllegalStateException(
                        "paypulse.jwt.signing-key-base64 must decode to at least 32 bytes for HS256");
            }
            this.key = Keys.hmacShaKeyFor(bytes);
            log.info("Loaded JWT signing key ({} bytes)", bytes.length);
        } else {
            this.key = Jwts.SIG.HS256.key().build();
            log.warn("No paypulse.jwt.signing-key-base64 configured — generated an EPHEMERAL JWT key. "
                    + "All access tokens are invalidated on restart. Never use this in production.");
        }
    }

    /** Mint an access token for a staff or customer user. */
    public String issueAccessToken(UUID userId, String email, String fullName, String role) {
        return issueToken(userId, email, fullName, role, properties.jwt().accessTtlSeconds(), null);
    }

    /** Mint a persistent, device-bound JWT session token for a financing client. */
    public String issueClientToken(UUID customerId, String phoneE164, String fullName, String role, UUID deviceId) {
        long ttl = Math.max(properties.jwt().refreshTtlSeconds(), 30L * 24 * 3600);
        return issueToken(customerId, phoneE164, fullName, role, ttl, deviceId);
    }

    private String issueToken(UUID userId, String email, String fullName, String role, long ttlSeconds, UUID deviceId) {
        Instant now = clock.instant();
        Instant exp = now.plus(Duration.ofSeconds(ttlSeconds));
        var builder = Jwts.builder()
                .issuer(properties.jwt().issuer())
                .subject(userId.toString())
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_NAME, fullName)
                .claim(CLAIM_ROLE, role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp));
        if (deviceId != null) {
            builder.claim("deviceId", deviceId.toString());
        }
        return builder.signWith(key).compact();
    }

    /**
     * Parse and verify a signed access token.
     *
     * @throws JwtException if the signature, issuer or expiry is invalid
     */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(properties.jwt().issuer())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public long accessTtlSeconds() {
        return properties.jwt().accessTtlSeconds();
    }

    public long refreshTtlSeconds() {
        return properties.jwt().refreshTtlSeconds();
    }
}

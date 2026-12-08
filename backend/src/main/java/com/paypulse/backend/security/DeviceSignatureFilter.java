package com.paypulse.backend.security;

import com.paypulse.backend.common.crypto.PemUtil;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Authenticates device-originated requests by verifying an ECDSA P-256
 * signature over a canonical string of the request, made with the device's
 * hardware-backed private key (attested at enrollment).
 *
 * <p>Only requests under {@code /api/v1/device/} are handled. The signed
 * canonical string is:
 * <pre>
 *   METHOD "\n" requestURI "\n" queryString "\n" timestamp "\n" nonce "\n" base64(sha256(body))
 * </pre>
 * The signature, timestamp and nonce arrive in headers; the timestamp must be
 * within {@value #CLOCK_SKEW_SECONDS}s of server time and the nonce must be
 * unseen (replay protection), so a captured request cannot be replayed later.
 */
@Component
public class DeviceSignatureFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(DeviceSignatureFilter.class);

    public static final String HEADER_DEVICE_ID = "X-Device-Id";
    public static final String HEADER_TIMESTAMP = "X-Device-Timestamp";
    public static final String HEADER_NONCE = "X-Device-Nonce";
    public static final String HEADER_SIGNATURE = "X-Device-Signature";

    private static final String DEVICE_PATH_PREFIX = "/api/v1/device/";
    private static final long CLOCK_SKEW_SECONDS = 300;
    private static final Duration NONCE_TTL = Duration.ofSeconds(CLOCK_SKEW_SECONDS * 2);
    private static final String SIGNATURE_ALG = "SHA256withECDSA";

    private final DeviceRepository deviceRepository;
    private final ReplayGuard replayGuard;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public DeviceSignatureFilter(DeviceRepository deviceRepository,
                                 ReplayGuard replayGuard,
                                 Clock clock,
                                 ObjectMapper objectMapper) {
        this.deviceRepository = deviceRepository;
        this.replayGuard = replayGuard;
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(DEVICE_PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        CachedBodyHttpServletRequest wrapped = new CachedBodyHttpServletRequest(request);

        String deviceIdHeader = request.getHeader(HEADER_DEVICE_ID);
        String timestamp = request.getHeader(HEADER_TIMESTAMP);
        String nonce = request.getHeader(HEADER_NONCE);
        String signature = request.getHeader(HEADER_SIGNATURE);

        if (deviceIdHeader == null || timestamp == null || nonce == null || signature == null) {
            // No device auth headers: leave unauthenticated; authorization will reject.
            chain.doFilter(wrapped, response);
            return;
        }

        try {
            UUID deviceId = UUID.fromString(deviceIdHeader);
            Optional<Device> maybeDevice = deviceRepository.findById(deviceId);
            if (maybeDevice.isEmpty() || maybeDevice.get().getDevicePublicKey() == null) {
                reject(response, "Unknown or unenrolled device");
                return;
            }
            Device device = maybeDevice.get();

            long ts = Long.parseLong(timestamp);
            long now = clock.instant().getEpochSecond();
            if (Math.abs(now - ts) > CLOCK_SKEW_SECONDS) {
                reject(response, "Stale device timestamp");
                return;
            }
            if (!replayGuard.firstUse(deviceId.toString(), nonce, NONCE_TTL)) {
                reject(response, "Replayed device request nonce");
                return;
            }

            String canonical = canonical(request, timestamp, nonce, wrapped.getCachedBody());
            PublicKey publicKey = PemUtil.readPublicKey(device.getDevicePublicKey(), "EC");
            if (!verify(publicKey, canonical, signature)) {
                reject(response, "Invalid device signature");
                return;
            }

            DevicePrincipal principal = new DevicePrincipal(device.getId(), device.getImei1());
            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                    principal, null, List.of(new SimpleGrantedAuthority(DevicePrincipal.AUTHORITY)));
            SecurityContextHolder.getContext().setAuthentication(auth);
            chain.doFilter(wrapped, response);
        } catch (IllegalArgumentException e) {
            reject(response, "Malformed device request");
        } catch (Exception e) {
            log.warn("Device signature verification error: {}", e.getMessage());
            reject(response, "Device signature verification failed");
        }
    }

    private static String canonical(HttpServletRequest request, String timestamp, String nonce, byte[] body)
            throws Exception {
        String query = request.getQueryString();
        String bodyHash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body));
        return request.getMethod() + "\n"
                + request.getRequestURI() + "\n"
                + (query == null ? "" : query) + "\n"
                + timestamp + "\n"
                + nonce + "\n"
                + bodyHash;
    }

    private static boolean verify(PublicKey key, String canonical, String base64Signature) throws Exception {
        Signature s = Signature.getInstance(SIGNATURE_ALG);
        s.initVerify(key);
        s.update(canonical.getBytes(StandardCharsets.UTF_8));
        return s.verify(Base64.getDecoder().decode(base64Signature));
    }

    private void reject(HttpServletResponse response, String detail) throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "type", "about:blank",
                "title", "Device authentication failed",
                "status", HttpServletResponse.SC_UNAUTHORIZED,
                "detail", detail,
                "code", "DEVICE_AUTH_FAILED"));
    }
}

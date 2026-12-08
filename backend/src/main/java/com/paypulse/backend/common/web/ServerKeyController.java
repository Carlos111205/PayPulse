package com.paypulse.backend.common.web;

import com.paypulse.backend.common.crypto.ServerSigningService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Publishes the server's signing <em>public</em> keys, indexed by {@code kid}.
 *
 * <p>Public keys are not secret. The DPC pins the current + next key at build
 * time and can refresh them here during key rotation; the
 * {@code tools/device-simulator} fetches them to verify signed leases and
 * commands. Signing private keys are never exposed.
 */
@RestController
@RequestMapping("/api/v1/public/keys")
public class ServerKeyController {

    private final ServerSigningService signingService;

    public ServerKeyController(ServerSigningService signingService) {
        this.signingService = signingService;
    }

    public record ServerKeysResponse(String kid, Map<String, String> keys) {
    }

    @GetMapping
    public ServerKeysResponse keys() {
        return new ServerKeysResponse(signingService.currentKid(), signingService.publicKeysPem());
    }
}

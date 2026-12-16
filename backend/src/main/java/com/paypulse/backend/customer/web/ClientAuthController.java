package com.paypulse.backend.customer.web;

import com.paypulse.backend.customer.service.CustomerPortalService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Frictionless phone-only authentication endpoint ({@code POST /api/v1/client/auth})
 * exclusively for end-user financing clients. Returns a scoped {@code ROLE_CLIENT}
 * JWT restricted to {@code /api/v1/client/**}; staff/admin accounts cannot log in here.
 */
@RestController
@RequestMapping("/api/v1/client")
public class ClientAuthController {

    private final CustomerPortalService portalService;

    public ClientAuthController(CustomerPortalService portalService) {
        this.portalService = portalService;
    }

    public record ClientAuthRequest(
            @NotBlank String phoneNumber,
            @NotBlank String deviceId) {
    }

    @PostMapping("/auth")
    public CustomerPortalService.ClientLoginResult authenticate(@Valid @RequestBody ClientAuthRequest request) {
        return portalService.clientLogin(request.phoneNumber(), request.deviceId());
    }
}

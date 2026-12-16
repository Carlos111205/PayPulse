package com.paypulse.backend.customer.web;

import com.paypulse.backend.customer.service.CustomerPortalService;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Frictionless client mobile app endpoints (phone-only login and active contract summary).
 */
@RestController
@RequestMapping("/api/v1/client")
public class ClientPortalController {

    private final CustomerPortalService portalService;

    public ClientPortalController(CustomerPortalService portalService) {
        this.portalService = portalService;
    }

    public record PhoneLoginRequest(
            @NotBlank String phoneNumber,
            @NotBlank String deviceId) {
    }

    @PostMapping("/login")
    public CustomerPortalService.ClientLoginResult login(@Valid @RequestBody PhoneLoginRequest request) {
        return portalService.clientLogin(request.phoneNumber(), request.deviceId());
    }

    @GetMapping("/contract/{phone}")
    public CustomerPortalService.ClientContractView contractByPhone(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable String phone) {
        return portalService.clientContractByPhone(principal.id(), principal.role(), phone);
    }
}

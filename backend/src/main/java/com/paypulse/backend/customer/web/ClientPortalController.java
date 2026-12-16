package com.paypulse.backend.customer.web;

import com.paypulse.backend.customer.service.CustomerPortalService;
import com.paypulse.backend.payment.service.PaymentService;
import com.paypulse.backend.payment.web.PaymentController;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * End-user client mobile app endpoints strictly scoped to {@code /api/v1/client/**}
 * ({@code ROLE_CLIENT}): active contract summary and mobile-money installment payments.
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

    public record ClientPaymentRequest(
            @NotNull UUID contractId,
            BigDecimal amount,
            String payerMsisdn,
            String payerEmail,
            String gateway) {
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

    @PostMapping("/payments/initiate")
    @ResponseStatus(HttpStatus.CREATED)
    public PaymentController.InitiateResponse initiatePayment(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @Valid @RequestBody ClientPaymentRequest request) {
        PaymentService.InitiatedPayment payment = portalService.initiateUnifiedPayment(
                principal.id(),
                principal.role(),
                request.contractId(),
                request.amount(),
                request.payerMsisdn(),
                request.payerEmail(),
                request.gateway());
        return new PaymentController.InitiateResponse(
                payment.paymentId(),
                payment.reference(),
                payment.status(),
                payment.browserUrl(),
                payment.pollUrl(),
                payment.instructions());
    }

    @GetMapping("/payments/{paymentId:[0-9a-fA-F-]+}/status")
    public CustomerPortalService.PaymentStatusView paymentStatus(
            @AuthenticationPrincipal AppUserPrincipal principal,
            @PathVariable UUID paymentId) {
        return portalService.checkUnifiedPaymentStatus(principal.id(), principal.role(), paymentId);
    }
}

package com.paypulse.backend.payment.web;

import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.common.money.Money;
import com.paypulse.backend.payment.service.PaymentService;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Agent-initiated payments: record a customer's mobile-money collection against
 * a contract. The customer completes the prompt on their phone.
 */
@RestController
@RequestMapping("/api/v1/agent/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    public record InitiateRequest(
            @NotNull UUID contractId,
            @NotNull @Positive BigDecimal amount,
            @NotNull CurrencyCode currency,
            String payerMsisdn,
            String payerEmail) {
    }

    public record InitiateResponse(
            UUID paymentId,
            String reference,
            String status,
            String browserUrl,
            String pollUrl,
            String instructions) {
    }

    @PostMapping("/initiate")
    @ResponseStatus(HttpStatus.CREATED)
    public InitiateResponse initiate(@RequestBody InitiateRequest request) {
        PaymentService.InitiatedPayment payment = paymentService.initiate(request.contractId(),
                Money.of(request.amount(), request.currency()), request.payerEmail(), request.payerMsisdn());
        return new InitiateResponse(payment.paymentId(), payment.reference(), payment.status(),
                payment.browserUrl(), payment.pollUrl(), payment.instructions());
    }
}

package com.paypulse.backend.payment.web;

import com.paypulse.backend.payment.service.PaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Inbound Pesepay {@code resultUrl} callback endpoint. Confirmation is always
 * verified server-to-server via Pesepay's encrypted {@code check-payment} API.
 */
@RestController
@RequestMapping("/api/v1/payments/webhook")
public class PesepayWebhookController {

    private final PaymentService paymentService;

    public PesepayWebhookController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/pesepay")
    public ResponseEntity<Void> receive(@RequestBody Map<String, Object> payload,
                                        @RequestHeader(value = "authorization", required = false) String authorization) {
        paymentService.handlePesepayWebhook(payload, authorization);
        return ResponseEntity.ok().build();
    }
}

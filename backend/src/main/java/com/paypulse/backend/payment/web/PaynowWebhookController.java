package com.paypulse.backend.payment.web;

import com.paypulse.backend.payment.service.PaymentService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Inbound gateway webhooks. Public (no bearer token): the request is
 * authenticated by the Paynow SHA-512 hash, verified constant-time in
 * {@link PaymentService}. The gateway expects a plain {@code 200} acknowledgement.
 */
@RestController
@RequestMapping("/api/v1/payments/webhook")
public class PaynowWebhookController {

    private final PaymentService paymentService;

    public PaynowWebhookController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping(value = "/paynow", consumes = {MediaType.APPLICATION_FORM_URLENCODED_VALUE, MediaType.ALL_VALUE})
    public ResponseEntity<Void> receive(@RequestParam MultiValueMap<String, String> params) {
        Map<String, String> fields = new LinkedHashMap<>();
        params.forEach((k, v) -> fields.put(k, v.isEmpty() ? null : v.get(0)));
        paymentService.handleWebhook(fields);
        return ResponseEntity.ok().build();
    }
}

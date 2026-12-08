package com.paypulse.backend.payment.gateway;

import com.paypulse.backend.common.money.Money;

import java.util.Map;

/**
 * Abstraction over a mobile-money gateway. Paynow is the only implementation
 * today, but the interface keeps the payment service independent of the
 * provider's transport details.
 */
public interface PaymentGateway {

    /** Stable gateway name persisted on {@code payment_transactions.gateway}. */
    String name();

    /** Begin a payment; the gateway returns a poll URL the server must verify against. */
    InitiateResult initiate(InitiateRequest request);

    /** Server-side poll of a {@code poll_url}; never trust a webhook body alone. */
    PollResult poll(String pollUrl);

    /** Constant-time verification of an inbound webhook's hash. */
    boolean verifyWebhookHash(Map<String, String> fields);

    record InitiateRequest(
            String reference,
            Money amount,
            String additionalInfo,
            String payerEmail,
            String returnUrl,
            String resultUrl) {
    }

    record InitiateResult(boolean ok, String status, String pollUrl, String browserUrl, String error) {
        public static InitiateResult failure(String error) {
            return new InitiateResult(false, null, null, null, error);
        }
    }

    record PollResult(boolean paid, boolean failed, String status, String paynowReference, String amount) {
    }
}

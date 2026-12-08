package com.paypulse.backend.payment.gateway;

import com.paypulse.backend.common.config.PayPulseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Paynow (EcoCash / InnBucks) gateway client.
 *
 * <p>Two transports are supported:
 * <ul>
 *   <li>{@code paypulse.paynow.use-mock=true} — the local {@code tools/paynow-mock}
 *       service, used for end-to-end tests and offline development.</li>
 *   <li>the real Paynow interface otherwise.</li>
 * </ul>
 *
 * <p>Inbound webhooks are never trusted on the body alone: the SHA-512 hash is
 * verified here, and the definitive state is confirmed by polling the
 * {@code pollurl} server-side (see {@code PaymentService}).
 */
@Service
public class PaynowGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(PaynowGateway.class);
    public static final String NAME = "PAYNOW";

    private static final String STATUS_OK = "ok";
    private static final String STATUS_PAID = "paid";
    private static final String STATUS_FAILED = "failed";
    private static final String STATUS_CANCELLED = "cancelled";

    private final PayPulseProperties properties;
    private final RestClient restClient;

    public PaynowGateway(PayPulseProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClient = restClientBuilder.build();
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public InitiateResult initiate(InitiateRequest request) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("id", properties.paynow().integrationId());
        fields.put("reference", request.reference());
        fields.put("amount", request.amount().amount().toPlainString());
        fields.put("additionalinfo", request.additionalInfo() == null ? "" : request.additionalInfo());
        fields.put("authemail", request.payerEmail() == null ? "" : request.payerEmail());
        fields.put("status", "Message");
        fields.put("returnurl", request.returnUrl() == null ? "" : request.returnUrl());
        fields.put("resulturl", request.resultUrl() == null ? "" : request.resultUrl());
        fields.put("hash", PaynowHash.compute(fields, PaynowHash.INITIATE_ORDER,
                properties.paynow().integrationKey()));

        String endpoint = properties.paynow().useMock()
                ? properties.paynow().mockBaseUrl() + "/interface/initiatetransaction"
                : properties.paynow().initiateUrl();

        try {
            String body = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(FormCodec.encode(fields))
                    .retrieve()
                    .body(String.class);
            Map<String, String> response = FormCodec.decode(body);
            String status = response.getOrDefault("status", "").toLowerCase();
            if (STATUS_OK.equals(status)) {
                return new InitiateResult(true, response.get("status"),
                        response.get("pollurl"), response.get("browserurl"), null);
            }
            return InitiateResult.failure(response.getOrDefault("error", "Paynow rejected the transaction"));
        } catch (Exception e) {
            log.warn("Paynow initiate failed for reference {}: {}", request.reference(), e.getMessage());
            return InitiateResult.failure("Gateway unreachable: " + e.getMessage());
        }
    }

    @Override
    public PollResult poll(String pollUrl) {
        try {
            String body = restClient.get().uri(pollUrl).retrieve().body(String.class);
            Map<String, String> response = FormCodec.decode(body);
            String status = response.getOrDefault("status", "").toLowerCase();
            boolean paid = STATUS_PAID.equals(status);
            boolean failed = STATUS_FAILED.equals(status) || STATUS_CANCELLED.equals(status);
            return new PollResult(paid, failed, response.get("status"),
                    response.get("paynowreference"), response.get("amount"));
        } catch (Exception e) {
            log.warn("Paynow poll failed for {}: {}", pollUrl, e.getMessage());
            return new PollResult(false, false, "UNKNOWN", null, null);
        }
    }

    @Override
    public boolean verifyWebhookHash(Map<String, String> fields) {
        String received = fields.get("hash");
        if (received == null) {
            return false;
        }
        String expected = PaynowHash.compute(fields, PaynowHash.WEBHOOK_ORDER, properties.paynow().integrationKey());
        return PaynowHash.verify(expected, received);
    }
}

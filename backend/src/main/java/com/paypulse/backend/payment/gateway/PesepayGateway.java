package com.paypulse.backend.payment.gateway;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paypulse.backend.common.config.PayPulseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Pesepay API v2 gateway client (redirect / hosted checkout + server-side
 * {@code check-payment} verification).
 */
@Service
public class PesepayGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(PesepayGateway.class);
    public static final String NAME = "PESEPAY";

    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final Set<String> TERMINAL_FAILURES = Set.of(
            "FAILED", "CANCELLED", "CANCELED", "TIME_OUT", "TIMED_OUT", "DECLINED", "ERROR");
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final PayPulseProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public PesepayGateway(PayPulseProperties properties,
                          RestClient.Builder restClientBuilder,
                          ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public InitiateResult initiate(InitiateRequest request) {
        PayPulseProperties.Pesepay cfg = properties.pesepay();
        if (cfg.integrationKey() == null || cfg.integrationKey().isBlank()
                || cfg.encryptionKey() == null || cfg.encryptionKey().isBlank()) {
            return InitiateResult.failure("Pesepay credentials are not configured");
        }

        Map<String, Object> amountDetails = new LinkedHashMap<>();
        amountDetails.put("amount", request.amount().amount());
        amountDetails.put("currencyCode", request.amount().currency().isoCode());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amountDetails", amountDetails);
        body.put("reasonForPayment",
                request.additionalInfo() == null || request.additionalInfo().isBlank()
                        ? "PayPulse " + request.reference()
                        : request.additionalInfo());
        body.put("resultUrl", request.resultUrl());
        body.put("returnUrl", request.returnUrl());
        body.put("merchantReference", request.reference());

        String baseUrl = cfg.baseUrl().replaceAll("/+$", "");
        String endpoint = baseUrl + "/payments-engine/v1/payments/initiate";

        try {
            String plaintext = objectMapper.writeValueAsString(body);
            String encrypted = PesepayCrypto.encrypt(plaintext, cfg.encryptionKey().trim());

            String rawResponse = restClient.post()
                    .uri(endpoint)
                    .header("authorization", cfg.integrationKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("payload", encrypted))
                    .retrieve()
                    .body(String.class);

            Map<String, Object> decrypted = decryptEnvelope(rawResponse, cfg.encryptionKey().trim());
            String referenceNumber = str(decrypted.get("referenceNumber"));
            String redirectUrl = str(decrypted.get("redirectUrl"));
            String pollUrl = str(decrypted.get("pollUrl"));
            if ((pollUrl == null || pollUrl.isBlank()) && referenceNumber != null && !referenceNumber.isBlank()) {
                pollUrl = baseUrl + "/payments-engine/v1/payments/check-payment?referenceNumber=" + referenceNumber;
            }
            if (redirectUrl == null || redirectUrl.isBlank()) {
                return InitiateResult.failure("Pesepay did not return a checkout URL");
            }
            return new InitiateResult(true, "INITIATED", pollUrl, redirectUrl, null);
        } catch (Exception e) {
            log.warn("Pesepay initiate failed for reference {}: {}", request.reference(), e.getMessage());
            return InitiateResult.failure("Pesepay request failed: " + e.getMessage());
        }
    }

    @Override
    public PollResult poll(String pollUrl) {
        PayPulseProperties.Pesepay cfg = properties.pesepay();
        if (cfg.integrationKey() == null || cfg.integrationKey().isBlank()
                || cfg.encryptionKey() == null || cfg.encryptionKey().isBlank()) {
            return new PollResult(false, false, "UNCONFIGURED", null, null);
        }
        try {
            String rawResponse = restClient.get()
                    .uri(pollUrl)
                    .header("authorization", cfg.integrationKey().trim())
                    .retrieve()
                    .body(String.class);

            Map<String, Object> decrypted = decryptEnvelope(rawResponse, cfg.encryptionKey().trim());
            String status = str(decrypted.get("transactionStatus"));
            String upper = status == null ? "UNKNOWN" : status.trim().toUpperCase();
            boolean paid = STATUS_SUCCESS.equals(upper);
            boolean failed = TERMINAL_FAILURES.contains(upper);
            String referenceNumber = str(decrypted.get("referenceNumber"));

            String amount = null;
            Object detailsObj = decrypted.get("amountDetails");
            if (detailsObj instanceof Map<?, ?> details) {
                amount = str(details.get("amount"));
            }
            return new PollResult(paid, failed, upper, referenceNumber, amount);
        } catch (Exception e) {
            log.warn("Pesepay poll failed for {}: {}", pollUrl, e.getMessage());
            return new PollResult(false, false, "UNKNOWN", null, null);
        }
    }

    @Override
    public boolean verifyWebhookHash(Map<String, String> fields) {
        String configuredKey = properties.pesepay().integrationKey();
        String receivedAuth = fields.get("_authorization");
        if (configuredKey == null || configuredKey.isBlank() || receivedAuth == null || receivedAuth.isBlank()) {
            return false;
        }
        return PesepayCrypto.constantTimeEquals(configuredKey.trim(), receivedAuth.trim());
    }

    private Map<String, Object> decryptEnvelope(String rawResponse, String encryptionKey) throws Exception {
        Map<String, Object> envelope = objectMapper.readValue(rawResponse, MAP_TYPE);
        String payload = str(envelope.get("payload"));
        if (payload == null || payload.isBlank()) {
            throw new IllegalStateException("Missing payload field in Pesepay response");
        }
        String decryptedJson = PesepayCrypto.decrypt(payload, encryptionKey);
        return objectMapper.readValue(decryptedJson, MAP_TYPE);
    }

    private static String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}

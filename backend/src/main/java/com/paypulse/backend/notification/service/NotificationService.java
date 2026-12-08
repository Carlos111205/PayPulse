package com.paypulse.backend.notification.service;

import com.paypulse.backend.common.config.PayPulseProperties;
import com.paypulse.backend.notification.domain.NotificationChannel;
import com.paypulse.backend.notification.domain.NotificationLog;
import com.paypulse.backend.notification.repo.NotificationLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.UUID;

/**
 * Outbound customer notifications (SMS and push).
 *
 * <p>The default {@code logging} provider writes the message to the log and a
 * {@link NotificationLog} row — enough for local development and CI. When a real
 * SMS provider is configured ({@code paypulse.sms.api-url}), the message is
 * posted to it. Delivery is best-effort: a provider failure is recorded, never
 * propagated into the caller's transaction, because a notification is never the
 * source of truth for money or lock state.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationLogRepository notificationLogRepository;
    private final PayPulseProperties properties;
    private final RestClient restClient;

    public NotificationService(NotificationLogRepository notificationLogRepository,
                               PayPulseProperties properties,
                               RestClient.Builder restClientBuilder) {
        this.notificationLogRepository = notificationLogRepository;
        this.properties = properties;
        this.restClient = restClientBuilder.build();
    }

    @Transactional
    public void sendSms(UUID subjectId, String subjectType, String phoneNumber, String templateCode, String message) {
        NotificationLog entry = newLog(subjectId, subjectType, NotificationChannel.SMS, templateCode);
        try {
            String apiUrl = properties.sms().apiUrl();
            if (apiUrl == null || apiUrl.isBlank()) {
                log.info("[SMS:{}] to {} :: {}", templateCode, phoneNumber, message);
                entry.setStatus("SENT");
            } else {
                restClient.post()
                        .uri(apiUrl)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Api-Key", properties.sms().apiKey())
                        .body(Map.of(
                                "to", phoneNumber,
                                "sender", properties.sms().senderId(),
                                "message", message))
                        .retrieve()
                        .toBodilessEntity();
                entry.setStatus("SENT");
            }
        } catch (Exception e) {
            log.warn("SMS send failed for {}: {}", phoneNumber, e.getMessage());
            entry.setStatus("FAILED");
        }
        notificationLogRepository.save(entry);
    }

    @Transactional
    public void sendPush(UUID subjectId, String subjectType, String fcmToken, String templateCode, String message) {
        NotificationLog entry = newLog(subjectId, subjectType, NotificationChannel.PUSH, templateCode);
        if (fcmToken == null || fcmToken.isBlank()) {
            entry.setStatus("SKIPPED");
            notificationLogRepository.save(entry);
            return;
        }
        // Firebase delivery is intentionally a no-op here; the outbox + FCM
        // adapter owns the actual send. We only record that a push was attempted.
        log.info("[PUSH:{}] to token {} :: {}", templateCode, mask(fcmToken), message);
        entry.setStatus(properties.firebase().enabled() ? "QUEUED" : "SENT");
        notificationLogRepository.save(entry);
    }

    private NotificationLog newLog(UUID subjectId, String subjectType, NotificationChannel channel, String templateCode) {
        NotificationLog entry = new NotificationLog();
        entry.setId(UUID.randomUUID());
        entry.setSubjectId(subjectId);
        entry.setSubjectType(subjectType);
        entry.setChannel(channel);
        entry.setTemplateCode(templateCode);
        entry.setLanguage("en");
        entry.setStatus("PENDING");
        return entry;
    }

    private static String mask(String token) {
        return token.length() <= 6 ? "***" : token.substring(0, 6) + "…";
    }
}

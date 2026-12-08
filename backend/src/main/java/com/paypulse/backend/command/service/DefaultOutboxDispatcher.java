package com.paypulse.backend.command.service;

import com.paypulse.backend.command.domain.OutboxEvent;
import com.paypulse.backend.device.domain.Device;
import com.paypulse.backend.device.repo.DeviceRepository;
import com.paypulse.backend.notification.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Default outbox dispatcher. Sends best-effort FCM wake-up hints for queued
 * device commands; devices always collect authoritative state on their next
 * heartbeat regardless of push delivery.
 */
@Component
public class DefaultOutboxDispatcher implements OutboxDispatcher {

    private static final Logger log = LoggerFactory.getLogger(DefaultOutboxDispatcher.class);

    private final DeviceRepository deviceRepository;
    private final NotificationService notificationService;

    public DefaultOutboxDispatcher(DeviceRepository deviceRepository, NotificationService notificationService) {
        this.deviceRepository = deviceRepository;
        this.notificationService = notificationService;
    }

    @Override
    public void dispatch(OutboxEvent event) {
        if ("DEVICE_COMMAND_QUEUED".equals(event.getEventType())) {
            Optional<Device> device = deviceRepository.findById(event.getAggregateId());
            if (device.isPresent()) {
                notificationService.sendPush(
                        device.get().getId(),
                        "DEVICE",
                        device.get().getFcmToken(),
                        "DEVICE_COMMAND_HINT",
                        "PayPulse command hint queued");
            }
            log.debug("Queued device command delivered as hint: {}", event.getPayload());
            return;
        }
        log.debug("Outbox event {} of type {} published", event.getId(), event.getEventType());
    }
}

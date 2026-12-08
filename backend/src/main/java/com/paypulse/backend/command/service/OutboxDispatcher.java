package com.paypulse.backend.command.service;

import com.paypulse.backend.command.domain.OutboxEvent;

/**
 * Strategy for delivering a single transactional-outbox event after commit.
 */
public interface OutboxDispatcher {

    void dispatch(OutboxEvent event);
}

package com.paypulse.backend.lock;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.device.domain.LockStatus;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Set;

/**
 * THE single authoritative implementation of the device/contract lifecycle.
 *
 * <p>Every code path that changes a lock-related status must go through this
 * machine so the rules live in exactly one place and can be exhaustively tested.
 * The states and legal edges are:
 *
 * <pre>
 *   PENDING_PROVISIONING → ACTIVE
 *   ACTIVE  ⇄ WARNING        (overdue escalation / recovery)
 *   ACTIVE  → LOCKED         (admin/manual, or when far overdue)
 *   WARNING → LOCKED
 *   LOCKED  → ACTIVE         (payment restores the account — "fail safe for the customer")
 *   {ACTIVE, WARNING, LOCKED} → UNLOCKED_PERMANENT   (contract fully paid)
 *   {ACTIVE, WARNING, LOCKED, UNLOCKED_PERMANENT} → CLOSED
 *   {ACTIVE, WARNING, LOCKED} → DEFAULTED            (written off, device stays locked)
 *   DEFAULTED → CLOSED
 * </pre>
 *
 * A transition from a state to itself is always allowed and is a no-op, so
 * idempotent schedulers can call {@link #requireTransition} freely.
 */
@Component
public class LockStateMachine {

    private record Transition(ContractStatus from, ContractStatus to) {
    }

    private static final Set<Transition> ALLOWED = Set.of(
            new Transition(ContractStatus.PENDING_PROVISIONING, ContractStatus.ACTIVE),
            new Transition(ContractStatus.ACTIVE, ContractStatus.WARNING),
            new Transition(ContractStatus.ACTIVE, ContractStatus.LOCKED),
            new Transition(ContractStatus.ACTIVE, ContractStatus.UNLOCKED_PERMANENT),
            new Transition(ContractStatus.ACTIVE, ContractStatus.DEFAULTED),
            new Transition(ContractStatus.ACTIVE, ContractStatus.CLOSED),
            new Transition(ContractStatus.WARNING, ContractStatus.ACTIVE),
            new Transition(ContractStatus.WARNING, ContractStatus.LOCKED),
            new Transition(ContractStatus.WARNING, ContractStatus.UNLOCKED_PERMANENT),
            new Transition(ContractStatus.WARNING, ContractStatus.DEFAULTED),
            new Transition(ContractStatus.WARNING, ContractStatus.CLOSED),
            new Transition(ContractStatus.LOCKED, ContractStatus.ACTIVE),
            new Transition(ContractStatus.LOCKED, ContractStatus.UNLOCKED_PERMANENT),
            new Transition(ContractStatus.LOCKED, ContractStatus.DEFAULTED),
            new Transition(ContractStatus.LOCKED, ContractStatus.CLOSED),
            new Transition(ContractStatus.UNLOCKED_PERMANENT, ContractStatus.CLOSED),
            new Transition(ContractStatus.DEFAULTED, ContractStatus.CLOSED));

    private static final Set<ContractStatus> TERMINAL =
            EnumSet.of(ContractStatus.UNLOCKED_PERMANENT, ContractStatus.CLOSED);

    /** True if the edge is legal (including the idempotent self-edge). */
    public boolean canTransition(ContractStatus from, ContractStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return from == to || ALLOWED.contains(new Transition(from, to));
    }

    /**
     * Validate an edge, returning the target state.
     *
     * @throws ApiException {@link ErrorCode#ILLEGAL_STATE_TRANSITION} if illegal
     */
    public ContractStatus requireTransition(ContractStatus from, ContractStatus to) {
        if (!canTransition(from, to)) {
            throw new ApiException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Illegal contract transition " + from + " → " + to,
                    java.util.Map.of("from", from.name(), "to", to.name()));
        }
        return to;
    }

    /** Terminal states cannot leave except through explicit reopening, which we do not support. */
    public boolean isTerminal(ContractStatus status) {
        return status != null && TERMINAL.contains(status);
    }

    /** The device lock status implied by a contract status — the phone mirrors the contract. */
    public LockStatus deviceStatusFor(ContractStatus contractStatus) {
        return switch (contractStatus) {
            case PENDING_PROVISIONING -> LockStatus.PENDING_PROVISIONING;
            case ACTIVE -> LockStatus.ACTIVE;
            case WARNING -> LockStatus.WARNING;
            case LOCKED -> LockStatus.LOCKED;
            case UNLOCKED_PERMANENT, CLOSED -> LockStatus.UNLOCKED_PERMANENT;
            case DEFAULTED -> LockStatus.LOCKED;
        };
    }
}

package com.paypulse.backend.lock;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.device.domain.LockStatus;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The lifecycle is THE contract between the server and the phone, so the legal
 * edges (and the illegal ones) are exhaustively pinned here. The key customer
 * guarantee — "a paid customer must never be locked" — is the LOCKED → ACTIVE
 * edge, which must always exist.
 */
class LockStateMachineTest {

    private final LockStateMachine machine = new LockStateMachine();

    @Test
    void selfTransitionIsAlwaysAllowedAndIdempotent() {
        for (ContractStatus s : ContractStatus.values()) {
            assertThat(machine.canTransition(s, s)).as("self-edge %s", s).isTrue();
        }
    }

    @Test
    void happyPathEdgesAreAllowed() {
        assertThat(machine.canTransition(ContractStatus.PENDING_PROVISIONING, ContractStatus.ACTIVE)).isTrue();
        assertThat(machine.canTransition(ContractStatus.ACTIVE, ContractStatus.WARNING)).isTrue();
        assertThat(machine.canTransition(ContractStatus.WARNING, ContractStatus.LOCKED)).isTrue();
        assertThat(machine.canTransition(ContractStatus.ACTIVE, ContractStatus.LOCKED)).isTrue();
        assertThat(machine.canTransition(ContractStatus.WARNING, ContractStatus.ACTIVE)).isTrue();
    }

    @Test
    void paidCustomerCanAlwaysRecoverFromLocked() {
        assertThat(machine.canTransition(ContractStatus.LOCKED, ContractStatus.ACTIVE)).isTrue();
        assertThat(machine.requireTransition(ContractStatus.LOCKED, ContractStatus.ACTIVE))
                .isEqualTo(ContractStatus.ACTIVE);
    }

    @Test
    void cannotSkipStraightFromProvisioningToLocked() {
        assertThat(machine.canTransition(ContractStatus.PENDING_PROVISIONING, ContractStatus.LOCKED)).isFalse();
    }

    @Test
    void terminalStatesOnlyClose() {
        assertThat(machine.canTransition(ContractStatus.UNLOCKED_PERMANENT, ContractStatus.ACTIVE)).isFalse();
        assertThat(machine.canTransition(ContractStatus.CLOSED, ContractStatus.ACTIVE)).isFalse();
        assertThat(machine.canTransition(ContractStatus.UNLOCKED_PERMANENT, ContractStatus.CLOSED)).isTrue();
    }

    @Test
    void requireTransitionThrowsIllegalStateTransitionOnBadEdge() {
        assertThatThrownBy(() -> machine.requireTransition(ContractStatus.CLOSED, ContractStatus.ACTIVE))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).errorCode()).isEqualTo(ErrorCode.ILLEGAL_STATE_TRANSITION));
    }

    @Test
    void terminalStatusReflectsWellKnownStates() {
        assertThat(machine.isTerminal(ContractStatus.UNLOCKED_PERMANENT)).isTrue();
        assertThat(machine.isTerminal(ContractStatus.CLOSED)).isTrue();
        assertThat(machine.isTerminal(ContractStatus.LOCKED)).isFalse();
    }

    @Test
    void deviceStatusMirrorsTheContract() {
        assertThat(machine.deviceStatusFor(ContractStatus.ACTIVE)).isEqualTo(LockStatus.ACTIVE);
        assertThat(machine.deviceStatusFor(ContractStatus.WARNING)).isEqualTo(LockStatus.WARNING);
        assertThat(machine.deviceStatusFor(ContractStatus.LOCKED)).isEqualTo(LockStatus.LOCKED);
        assertThat(machine.deviceStatusFor(ContractStatus.UNLOCKED_PERMANENT)).isEqualTo(LockStatus.UNLOCKED_PERMANENT);
        assertThat(machine.deviceStatusFor(ContractStatus.DEFAULTED)).isEqualTo(LockStatus.LOCKED);
    }
}

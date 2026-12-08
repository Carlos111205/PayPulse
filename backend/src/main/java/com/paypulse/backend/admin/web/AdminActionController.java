package com.paypulse.backend.admin.web;

import com.paypulse.backend.admin.service.AdminActionService;
import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.domain.GraceExtension;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Privileged device actions for the admin console (ADMIN only). Every action
 * requires a reason; permanent release additionally enforces four-eyes.
 */
@RestController
@RequestMapping("/api/v1/admin/devices")
public class AdminActionController {

    private final AdminActionService adminActionService;

    public AdminActionController(AdminActionService adminActionService) {
        this.adminActionService = adminActionService;
    }

    public record ReasonRequest(@NotBlank String reason) {
    }

    public record TemporaryUnlockRequest(@NotBlank String reason, @NotNull Instant until) {
    }

    public record GraceRequest(@NotBlank String reason, @NotNull @Positive Integer hours) {
    }

    public record ReleaseRequest(@NotBlank String reason, String secondApproverEmail) {
    }

    public record ActionResponse(UUID contractId, String contractReference, String status, String detail) {
    }

    @PostMapping("/{contractId}/lock")
    public ActionResponse lock(@AuthenticationPrincipal AppUserPrincipal principal,
                               @PathVariable UUID contractId,
                               @Valid @RequestBody ReasonRequest request) {
        Contract contract = adminActionService.forceLock(contractId, principal.id(), request.reason());
        return new ActionResponse(contract.getId(), contract.getContractReference(),
                contract.getStatus().name(), "LOCKED");
    }

    @PostMapping("/{contractId}/temporary-unlock")
    public ActionResponse temporaryUnlock(@AuthenticationPrincipal AppUserPrincipal principal,
                                          @PathVariable UUID contractId,
                                          @Valid @RequestBody TemporaryUnlockRequest request) {
        Contract contract = adminActionService.temporaryUnlock(contractId, principal.id(), request.reason(),
                request.until());
        return new ActionResponse(contract.getId(), contract.getContractReference(),
                contract.getStatus().name(), "UNLOCKED_UNTIL_" + request.until());
    }

    @PostMapping("/{contractId}/grace")
    public ActionResponse grace(@AuthenticationPrincipal AppUserPrincipal principal,
                                @PathVariable UUID contractId,
                                @Valid @RequestBody GraceRequest request) {
        GraceExtension extension = adminActionService.grantGrace(contractId, principal.id(), request.reason(),
                Duration.ofHours(request.hours()));
        return new ActionResponse(contractId, extension.getContract().getContractReference(),
                extension.getContract().getStatus().name(), "GRACE_UNTIL_" + extension.getExpiresAt());
    }

    @PostMapping("/{contractId}/release")
    public ActionResponse release(@AuthenticationPrincipal AppUserPrincipal principal,
                                  @PathVariable UUID contractId,
                                  @Valid @RequestBody ReleaseRequest request) {
        Contract contract = adminActionService.permanentRelease(contractId, principal.id(), request.reason(),
                request.secondApproverEmail());
        return new ActionResponse(contract.getId(), contract.getContractReference(),
                contract.getStatus().name(), "UNLOCKED_PERMANENT");
    }
}

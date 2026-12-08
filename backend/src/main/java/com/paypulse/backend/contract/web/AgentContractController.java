package com.paypulse.backend.contract.web;

import com.paypulse.backend.contract.domain.Contract;
import com.paypulse.backend.contract.repo.ContractRepository;
import com.paypulse.backend.contract.service.ContractProvisioningService;
import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Agent-facing contract API: create a financing contract and read it back.
 * Both the admin and field-agent roles may use these endpoints.
 */
@RestController
@RequestMapping("/api/v1/agent/contracts")
public class AgentContractController {

    private final ContractProvisioningService provisioningService;
    private final ContractRepository contractRepository;

    public AgentContractController(ContractProvisioningService provisioningService,
                                   ContractRepository contractRepository) {
        this.provisioningService = provisioningService;
        this.contractRepository = contractRepository;
    }

    public record CreateContractRequest(
            @NotBlank String customerFullName,
            @NotBlank String nationalIdNumber,
            @NotBlank String phoneNumber,
            String altPhoneNumber,
            String residentialAddress,
            String guarantorName,
            String guarantorPhone,
            @NotBlank String deviceImei,
            String deviceSerialNumber,
            String deviceModel,
            String manufacturer,
            @NotNull @Positive BigDecimal devicePrice,
            @NotNull UUID planId,
            @NotNull Instant firstDueDate,
            String consentVersion) {
    }

    public record ContractResponse(
            UUID id,
            String contractReference,
            String status,
            String currency,
            BigDecimal totalPrice,
            BigDecimal depositPaid,
            BigDecimal financedAmount,
            BigDecimal principalBalance,
            BigDecimal installmentAmount,
            String repaymentFrequency,
            int termInstallments,
            Instant nextDueDate,
            UUID deviceId,
            String deviceImei,
            UUID customerId,
            String customerName) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ContractResponse create(@AuthenticationPrincipal AppUserPrincipal principal,
                                   @Valid @RequestBody CreateContractRequest request) {
        Contract contract = provisioningService.create(new ContractProvisioningService.CreateContractCommand(
                request.customerFullName(),
                request.nationalIdNumber(),
                request.phoneNumber(),
                request.altPhoneNumber(),
                request.residentialAddress(),
                request.guarantorName(),
                request.guarantorPhone(),
                request.deviceImei(),
                request.deviceSerialNumber(),
                request.deviceModel(),
                request.manufacturer(),
                request.devicePrice(),
                request.planId(),
                request.firstDueDate(),
                request.consentVersion()), principal.id());
        return toResponse(contract);
    }

    @GetMapping("/{contractReference}")
    public ContractResponse get(@PathVariable String contractReference) {
        Contract contract = contractRepository.findByContractReference(contractReference)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown contract " + contractReference));
        return toResponse(contract);
    }

    private ContractResponse toResponse(Contract c) {
        return new ContractResponse(
                c.getId(),
                c.getContractReference(),
                c.getStatus().name(),
                c.getCurrency().isoCode(),
                c.getTotalPrice(),
                c.getDepositPaid(),
                c.getFinancedAmount(),
                c.getPrincipalBalance(),
                c.getInstallmentAmount(),
                c.getRepaymentFrequency().name(),
                c.getPlan() == null ? 0 : c.getPlan().getTermInstallments(),
                c.getNextDueDate(),
                c.getDevice().getId(),
                c.getDevice().getImei1(),
                c.getCustomer().getId(),
                c.getCustomer().getFullName());
    }
}

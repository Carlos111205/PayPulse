package com.paypulse.backend.admin.web;

import com.paypulse.backend.common.error.ApiException;
import com.paypulse.backend.common.error.ErrorCode;
import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.contract.domain.FinancingPlan;
import com.paypulse.backend.contract.domain.RepaymentFrequency;
import com.paypulse.backend.contract.repo.FinancingPlanRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Financing-plan management for the admin console (ADMIN only).
 */
@RestController
@RequestMapping("/api/v1/admin/plans")
public class AdminPlanController {

    private final FinancingPlanRepository planRepository;

    public AdminPlanController(FinancingPlanRepository planRepository) {
        this.planRepository = planRepository;
    }

    public record CreatePlanRequest(@NotBlank String name,
                                    @NotNull @PositiveOrZero BigDecimal depositPercent,
                                    @NotNull @PositiveOrZero BigDecimal markupPercent,
                                    @NotNull @Positive Integer termInstallments,
                                    @NotNull RepaymentFrequency frequency,
                                    @NotNull CurrencyCode currency) {
    }

    public record SetActiveRequest(boolean active) {
    }

    public record PlanResponse(UUID id, String name, BigDecimal depositPercent, BigDecimal markupPercent,
                               int termInstallments, String frequency, String currency, boolean active) {
        static PlanResponse of(FinancingPlan p) {
            return new PlanResponse(p.getId(), p.getName(), p.getDepositPercent(), p.getMarkupPercent(),
                    p.getTermInstallments(), p.getFrequency().name(), p.getCurrency().isoCode(), p.isActive());
        }
    }

    @GetMapping
    public List<PlanResponse> list() {
        return planRepository.findAll().stream().map(PlanResponse::of).toList();
    }

    @PostMapping
    public PlanResponse create(@Valid @RequestBody CreatePlanRequest request) {
        FinancingPlan plan = new FinancingPlan();
        plan.setId(UUID.randomUUID());
        plan.setName(request.name());
        plan.setDepositPercent(request.depositPercent());
        plan.setMarkupPercent(request.markupPercent());
        plan.setTermInstallments(request.termInstallments());
        plan.setFrequency(request.frequency());
        plan.setCurrency(request.currency());
        plan.setActive(true);
        planRepository.save(plan);
        return PlanResponse.of(plan);
    }

    @PutMapping("/{planId}/active")
    public PlanResponse setActive(@PathVariable UUID planId, @RequestBody SetActiveRequest request) {
        FinancingPlan plan = planRepository.findById(planId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Unknown plan"));
        plan.setActive(request.active());
        planRepository.save(plan);
        return PlanResponse.of(plan);
    }
}

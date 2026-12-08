package com.paypulse.backend.admin.web;

import com.paypulse.backend.admin.service.AuditService;
import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.ledger.domain.ExchangeRate;
import com.paypulse.backend.ledger.repo.ExchangeRateRepository;
import com.paypulse.backend.security.AppUserPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * FX-rate entry for cross-currency settlement (ADMIN / FINANCE_OFFICER).
 */
@RestController
@RequestMapping("/api/v1/admin/exchange-rates")
public class AdminExchangeRateController {

    private final ExchangeRateRepository exchangeRateRepository;
    private final AuditService auditService;

    public AdminExchangeRateController(ExchangeRateRepository exchangeRateRepository, AuditService auditService) {
        this.exchangeRateRepository = exchangeRateRepository;
        this.auditService = auditService;
    }

    public record CreateRateRequest(@NotNull LocalDate rateDate,
                                    @NotBlank String source,
                                    @NotNull CurrencyCode baseCurrency,
                                    @NotNull CurrencyCode quoteCurrency,
                                    @NotNull @Positive BigDecimal rate) {
    }

    public record RateResponse(UUID id, LocalDate rateDate, String source, String baseCurrency,
                               String quoteCurrency, BigDecimal rate) {
        static RateResponse of(ExchangeRate r) {
            return new RateResponse(r.getId(), r.getRateDate(), r.getSource(),
                    r.getBaseCurrency().name(), r.getQuoteCurrency().name(), r.getRate());
        }
    }

    @GetMapping
    public List<RateResponse> list() {
        return exchangeRateRepository.findAll(Sort.by(Sort.Direction.DESC, "rateDate")).stream()
                .map(RateResponse::of).toList();
    }

    @PostMapping
    public RateResponse create(@AuthenticationPrincipal AppUserPrincipal principal,
                               @Valid @RequestBody CreateRateRequest request) {
        ExchangeRate rate = new ExchangeRate();
        rate.setId(UUID.randomUUID());
        rate.setRateDate(request.rateDate());
        rate.setSource(request.source());
        rate.setBaseCurrency(request.baseCurrency());
        rate.setQuoteCurrency(request.quoteCurrency());
        rate.setRate(request.rate());
        exchangeRateRepository.save(rate);
        auditService.record(principal.id(), "USER", "FX_RATE_ENTERED", "EXCHANGE_RATE", rate.getId(), null, null,
                "{\"base\":\"" + request.baseCurrency().name() + "\",\"quote\":\""
                        + request.quoteCurrency().name() + "\",\"rate\":\"" + request.rate().toPlainString() + "\"}");
        return RateResponse.of(rate);
    }
}

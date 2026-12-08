package com.paypulse.backend.ledger.repo;

import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.ledger.domain.ExchangeRate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ExchangeRateRepository extends JpaRepository<ExchangeRate, UUID> {

    Optional<ExchangeRate> findTopByBaseCurrencyAndQuoteCurrencyOrderByRateDateDesc(CurrencyCode baseCurrency,
                                                                                    CurrencyCode quoteCurrency);
}

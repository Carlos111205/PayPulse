package com.paypulse.backend.reporting.service;

import com.paypulse.backend.device.domain.LockStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Portfolio KPIs and analytical reports.
 *
 * <p>Rates are computed from the underlying set-based aggregates and rounded
 * HALF_EVEN to two places; money is never produced as {@code double}.
 */
@Service
public class ReportingService {

    private final ReportingDao dao;
    private final Clock clock;

    public ReportingService(ReportingDao dao, Clock clock) {
        this.dao = dao;
        this.clock = clock;
    }

    public record CurrencyAmount(String currency, BigDecimal amount) {
    }

    public record Kpi(int activeDevices, int lockedDevices, int liveContracts, int overdueContracts,
                      BigDecimal overdueRatePercent, List<CurrencyAmount> collectionsToday,
                      List<CurrencyAmount> outstandingByCurrency) {
    }

    public record ParEntry(String currency, BigDecimal totalOutstanding, BigDecimal overdue1,
                           BigDecimal overdue7, BigDecimal overdue30, BigDecimal par1Percent,
                           BigDecimal par7Percent, BigDecimal par30Percent) {
    }

    public record AgingEntry(String bucket, int contracts, BigDecimal balance) {
    }

    public record CollectionEfficiency(Instant from, Instant to, BigDecimal collected, BigDecimal due,
                                       BigDecimal efficiencyPercent) {
    }

    public record AgentLeader(String agentId, String agentName, int contracts, BigDecimal collected) {
    }

    public record CohortPoint(String cohortMonth, int monthOffset, int contracts, BigDecimal collected) {
    }

    @Transactional(readOnly = true)
    public Kpi kpi() {
        Instant now = clock.instant();
        int activeDevices = dao.countDevicesByLockStatus(LockStatus.ACTIVE.name());
        int lockedDevices = dao.countDevicesByLockStatus(LockStatus.LOCKED.name());
        ReportingDao.PortfolioCounts counts = dao.portfolioCounts(now);

        BigDecimal overdueRate = counts.live() == 0
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(counts.overdue())
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(counts.live()), 2, RoundingMode.HALF_EVEN);

        return new Kpi(activeDevices, lockedDevices, counts.live(), counts.overdue(), overdueRate,
                toCurrencyAmounts(dao.collectionsBetween(startOfToday(), endOfToday())),
                toCurrencyAmounts(dao.outstandingLiveByCurrency()));
    }

    @Transactional(readOnly = true)
    public List<ParEntry> portfolioAtRisk() {
        Instant now = clock.instant();
        return dao.parByCurrency(now.minus(Duration.ofDays(1)), now.minus(Duration.ofDays(7)),
                        now.minus(Duration.ofDays(30))).stream()
                .map(r -> new ParEntry(r.currency(), r.totalOutstanding(), r.overdue1(), r.overdue7(),
                        r.overdue30(), percent(r.overdue1(), r.totalOutstanding()),
                        percent(r.overdue7(), r.totalOutstanding()),
                        percent(r.overdue30(), r.totalOutstanding())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AgingEntry> aging() {
        Instant now = clock.instant();
        return dao.agingBuckets(now, now.minus(Duration.ofDays(7)), now.minus(Duration.ofDays(30))).stream()
                .map(r -> new AgingEntry(r.bucket(), r.contracts(), r.balance()))
                .toList();
    }

    @Transactional(readOnly = true)
    public CollectionEfficiency collectionEfficiency(Instant from, Instant to) {
        BigDecimal collected = dao.collectionsBetween(from, to).stream()
                .map(ReportingDao.CurrencyRow::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal due = dao.amountDueBetween(from, to);
        return new CollectionEfficiency(from, to, collected, due, percent(collected, due));
    }

    @Transactional(readOnly = true)
    public List<AgentLeader> agentLeaderboard(Instant from, Instant to) {
        return dao.agentLeaderboard(from, to).stream()
                .map(r -> new AgentLeader(String.valueOf(r.agentId()), r.agentName(), r.contracts(), r.collected()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<CohortPoint> cohortCurves(Instant cohortFloor) {
        return dao.cohortCurves(cohortFloor).stream()
                .map(r -> new CohortPoint(r.cohortMonth(), r.monthOffset(), r.contracts(), r.collected()))
                .toList();
    }

    private Instant startOfToday() {
        return LocalDate.now(clock).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private Instant endOfToday() {
        return LocalDate.now(clock).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static List<CurrencyAmount> toCurrencyAmounts(List<ReportingDao.CurrencyRow> rows) {
        return rows.stream().map(r -> new CurrencyAmount(r.currency(), r.amount())).toList();
    }

    private static BigDecimal percent(BigDecimal numerator, BigDecimal denominator) {
        if (denominator == null || denominator.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return numerator.multiply(BigDecimal.valueOf(100)).divide(denominator, 2, RoundingMode.HALF_EVEN);
    }
}

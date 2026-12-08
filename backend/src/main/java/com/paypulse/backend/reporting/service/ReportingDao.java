package com.paypulse.backend.reporting.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Read-only analytical queries over the operational tables.
 *
 * <p>Reporting uses hand-written SQL through {@link JdbcTemplate} rather than
 * the JPA entities: these aggregates (KPI counts, portfolio-at-risk, cohorts)
 * are set-based and would be wasteful to express as object graphs. All money is
 * read as {@link BigDecimal} straight from {@code NUMERIC} columns.
 */
@Repository
public class ReportingDao {

    private final JdbcTemplate jdbc;

    public ReportingDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Portfolio-at-risk row per currency. */
    public record ParRow(String currency, BigDecimal totalOutstanding, BigDecimal overdue1,
                         BigDecimal overdue7, BigDecimal overdue30) {
    }

    /** Aging bucket row for the collections canvas. */
    public record AgingRow(String bucket, int contracts, BigDecimal balance) {
    }

    /** Currency aggregate (collections, outstanding, ...). */
    public record CurrencyRow(String currency, BigDecimal amount) {
    }

    /** Agent performance row. */
    public record AgentRow(UUID agentId, String agentName, int contracts, BigDecimal collected) {
    }

    /** Cohort repayment-curve point. */
    public record CohortRow(String cohortMonth, int monthOffset, int contracts, BigDecimal collected) {
    }

    /** Contract counts at portfolio level. */
    public record PortfolioCounts(int live, int overdue) {
    }

    public int countDevicesByLockStatus(String lockStatus) {
        Integer n = jdbc.queryForObject(
                "select count(*) from devices where lock_status = ?", Integer.class, lockStatus);
        return n == null ? 0 : n;
    }

    public PortfolioCounts portfolioCounts(Instant now) {
        return jdbc.queryForObject(
                """
                select count(*) filter (where status in ('ACTIVE','WARNING','LOCKED')) as live,
                       count(*) filter (where status in ('ACTIVE','WARNING','LOCKED') and next_due_date < ?) as overdue
                from contracts
                """,
                (rs, rowNum) -> new PortfolioCounts(rs.getInt("live"), rs.getInt("overdue")),
                Timestamp.from(now));
    }

    public List<CurrencyRow> collectionsBetween(Instant from, Instant to) {
        return jdbc.query(
                """
                select currency, coalesce(sum(amount), 0) as amount
                from ledger_entries
                where account = 'CASH' and direction = 'DEBIT' and ref_type = 'PAYMENT'
                  and created_at >= ? and created_at < ?
                group by currency
                order by currency
                """,
                (rs, rowNum) -> new CurrencyRow(rs.getString("currency"), rs.getBigDecimal("amount")),
                Timestamp.from(from), Timestamp.from(to));
    }

    public List<CurrencyRow> outstandingLiveByCurrency() {
        return jdbc.query(
                """
                select currency, coalesce(sum(principal_balance), 0) as amount
                from contracts
                where status in ('ACTIVE','WARNING','LOCKED')
                group by currency
                order by currency
                """,
                (rs, rowNum) -> new CurrencyRow(rs.getString("currency"), rs.getBigDecimal("amount")));
    }

    public List<ParRow> parByCurrency(Instant oneDayAgo, Instant sevenDaysAgo, Instant thirtyDaysAgo) {
        return jdbc.query(
                """
                select currency,
                       coalesce(sum(principal_balance) filter (where status in ('ACTIVE','WARNING','LOCKED')), 0) as total_outstanding,
                       coalesce(sum(principal_balance) filter (where status in ('ACTIVE','WARNING','LOCKED') and next_due_date < ?), 0) as overdue_1,
                       coalesce(sum(principal_balance) filter (where status in ('ACTIVE','WARNING','LOCKED') and next_due_date < ?), 0) as overdue_7,
                       coalesce(sum(principal_balance) filter (where status in ('ACTIVE','WARNING','LOCKED') and next_due_date < ?), 0) as overdue_30
                from contracts
                group by currency
                order by currency
                """,
                (rs, rowNum) -> new ParRow(
                        rs.getString("currency"),
                        rs.getBigDecimal("total_outstanding"),
                        rs.getBigDecimal("overdue_1"),
                        rs.getBigDecimal("overdue_7"),
                        rs.getBigDecimal("overdue_30")),
                Timestamp.from(oneDayAgo), Timestamp.from(sevenDaysAgo), Timestamp.from(thirtyDaysAgo));
    }

    public List<AgingRow> agingBuckets(Instant now, Instant sevenDaysAgo, Instant thirtyDaysAgo) {
        return jdbc.query(
                """
                select case
                         when next_due_date is null or next_due_date >= ? then 'CURRENT'
                         when next_due_date >= ? then '1-7'
                         when next_due_date >= ? then '8-30'
                         else '30+'
                       end as bucket,
                       count(*) as contracts,
                       coalesce(sum(principal_balance), 0) as balance
                from contracts
                where status in ('ACTIVE','WARNING','LOCKED')
                group by bucket
                """,
                (rs, rowNum) -> new AgingRow(
                        rs.getString("bucket"), rs.getInt("contracts"), rs.getBigDecimal("balance")),
                Timestamp.from(now), Timestamp.from(sevenDaysAgo), Timestamp.from(thirtyDaysAgo));
    }

    public BigDecimal amountDueBetween(Instant from, Instant to) {
        BigDecimal due = jdbc.queryForObject(
                """
                select coalesce(sum(amount), 0)
                from installment_schedules
                where due_date >= ? and due_date < ?
                """,
                BigDecimal.class,
                Timestamp.from(from), Timestamp.from(to));
        return due == null ? BigDecimal.ZERO : due;
    }

    public List<AgentRow> agentLeaderboard(Instant from, Instant to) {
        return jdbc.query(
                """
                select c.agent_id as agent_id,
                       u.full_name as agent_name,
                       count(distinct c.id) as contracts,
                       coalesce(sum(le.amount), 0) as collected
                from ledger_entries le
                join contracts c on c.id = le.contract_id
                join users u on u.id = c.agent_id
                where le.account = 'CASH' and le.direction = 'DEBIT' and le.ref_type = 'PAYMENT'
                  and le.created_at >= ? and le.created_at < ?
                group by c.agent_id, u.full_name
                order by collected desc
                """,
                (rs, rowNum) -> new AgentRow(
                        rs.getObject("agent_id", UUID.class),
                        rs.getString("agent_name"),
                        rs.getInt("contracts"),
                        rs.getBigDecimal("collected")),
                Timestamp.from(from), Timestamp.from(to));
    }

    public List<CohortRow> cohortCurves(Instant cohortFloor) {
        return jdbc.query(
                """
                select to_char(date_trunc('month', c.created_at), 'YYYY-MM') as cohort_month,
                       cast((extract(year from le.created_at) - extract(year from c.created_at)) * 12
                            + (extract(month from le.created_at) - extract(month from c.created_at)) as int) as month_offset,
                       count(distinct c.id) as contracts,
                       coalesce(sum(le.amount), 0) as collected
                from contracts c
                join ledger_entries le on le.contract_id = c.id
                     and le.account = 'CASH' and le.direction = 'DEBIT' and le.ref_type = 'PAYMENT'
                where c.created_at >= ?
                group by cohort_month, month_offset
                order by cohort_month, month_offset
                """,
                (rs, rowNum) -> new CohortRow(
                        rs.getString("cohort_month"),
                        rs.getInt("month_offset"),
                        rs.getInt("contracts"),
                        rs.getBigDecimal("collected")),
                Timestamp.from(cohortFloor));
    }
}

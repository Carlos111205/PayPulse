package com.paypulse.backend.reporting.web;

import com.paypulse.backend.admin.service.FleetService;
import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.contract.domain.ContractStatus;
import com.paypulse.backend.reporting.service.ReportingService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Reporting API for the admin/finance console (ADMIN, FINANCE_OFFICER).
 *
 * <p>Exposes portfolio KPIs (per currency), portfolio-at-risk (PAR1/7/30),
 * collections aging, collection efficiency, agent leaderboard, cohort repayment
 * curves, and a CSV export of the fleet.
 */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportingController {

    private final ReportingService reportingService;
    private final FleetService fleetService;

    public ReportingController(ReportingService reportingService, FleetService fleetService) {
        this.reportingService = reportingService;
        this.fleetService = fleetService;
    }

    @GetMapping("/kpi")
    public ReportingService.Kpi kpi() {
        return reportingService.kpi();
    }

    @GetMapping("/par")
    public List<ReportingService.ParEntry> portfolioAtRisk() {
        return reportingService.portfolioAtRisk();
    }

    @GetMapping("/aging")
    public List<ReportingService.AgingEntry> aging() {
        return reportingService.aging();
    }

    @GetMapping("/collection-efficiency")
    public ReportingService.CollectionEfficiency collectionEfficiency(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        return reportingService.collectionEfficiency(from, to);
    }

    @GetMapping("/agent-leaderboard")
    public List<ReportingService.AgentLeader> agentLeaderboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to) {
        Instant end = to == null ? Instant.now() : to;
        Instant start = from == null ? end.minus(Duration.ofDays(30)) : from;
        return reportingService.agentLeaderboard(start, end);
    }

    @GetMapping("/cohorts")
    public List<ReportingService.CohortPoint> cohorts(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant since) {
        Instant floor = since == null ? Instant.now().minus(Duration.ofDays(365)) : since;
        return reportingService.cohortCurves(floor);
    }

    @GetMapping(value = "/fleet.csv", produces = "text/csv")
    public ResponseEntity<String> fleetCsv(
            @RequestParam(required = false) ContractStatus status,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) UUID planId,
            @RequestParam(defaultValue = "false") boolean offlineOnly,
            @RequestParam(required = false) String q) {
        var filter = new FleetService.FleetFilter(status, agentId, currency, planId, offlineOnly, q);
        var page = fleetService.search(filter, PageRequest.of(0, 5000,
                Sort.by(Sort.Direction.DESC, "createdAt")));

        StringBuilder csv = new StringBuilder();
        csv.append("contract_reference,status,currency,principal_balance,next_due_date,imei,model,")
                .append("lock_status,lock_reason,last_heartbeat_at,customer_name,customer_phone,agent_name\n");
        for (FleetService.FleetRow r : page.getContent()) {
            csv.append(csv(r.contractReference())).append(',')
                    .append(csv(r.status())).append(',')
                    .append(csv(r.currency())).append(',')
                    .append(csv(r.principalBalance() == null ? "" : r.principalBalance().toPlainString())).append(',')
                    .append(csv(r.nextDueDate() == null ? "" : r.nextDueDate().toString())).append(',')
                    .append(csv(r.imei1())).append(',')
                    .append(csv(r.deviceModel())).append(',')
                    .append(csv(r.lockStatus())).append(',')
                    .append(csv(r.lockReason())).append(',')
                    .append(csv(r.lastHeartbeatAt() == null ? "" : r.lastHeartbeatAt().toString())).append(',')
                    .append(csv(r.customerName())).append(',')
                    .append(csv(r.customerPhone())).append(',')
                    .append(csv(r.agentName())).append('\n');
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"fleet.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv.toString());
    }

    private static String csv(String value) {
        if (value == null) {
            return "";
        }
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }
}

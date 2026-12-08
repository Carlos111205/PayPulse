package com.paypulse.backend.admin.web;

import com.paypulse.backend.admin.service.FleetService;
import com.paypulse.backend.common.money.CurrencyCode;
import com.paypulse.backend.contract.domain.ContractStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Admin fleet console: server-side paginated, filterable search plus full
 * device/contract detail. Restricted to {@code /api/v1/admin/**} (ADMIN).
 */
@RestController
@RequestMapping("/api/v1/admin/fleet")
public class AdminFleetController {

    private static final int MAX_PAGE_SIZE = 200;

    private final FleetService fleetService;

    public AdminFleetController(FleetService fleetService) {
        this.fleetService = fleetService;
    }

    public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
        static <T> PageResponse<T> of(Page<T> page) {
            return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(),
                    page.getTotalElements(), page.getTotalPages());
        }
    }

    @GetMapping
    public PageResponse<FleetService.FleetRow> search(
            @RequestParam(required = false) ContractStatus status,
            @RequestParam(required = false) UUID agentId,
            @RequestParam(required = false) CurrencyCode currency,
            @RequestParam(required = false) UUID planId,
            @RequestParam(required = false, defaultValue = "false") boolean offlineOnly,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") Sort.Direction direction) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), safeSize, Sort.by(direction, sortBy));
        FleetService.FleetFilter filter = new FleetService.FleetFilter(status, agentId, currency, planId,
                offlineOnly, q);
        return PageResponse.of(fleetService.search(filter, pageable));
    }

    @GetMapping("/{contractId}")
    public FleetService.Detail detail(@PathVariable UUID contractId) {
        return fleetService.detail(contractId);
    }
}

package com.saasbilling.web;

import com.saasbilling.service.UsageService;
import com.saasbilling.tenant.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/usage")
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    public record RecordUsageRequest(
            @NotBlank String eventId,
            @NotBlank String metricName,
            @Min(1) long quantity
    ) {}

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MEMBER', 'BILLING_VIEWER')")
    public UsageService.UsageSummaryDto getSummary() {
        return usageService.getSummary(requireTenant());
    }

    @PostMapping("/events")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MEMBER')")
    public UsageService.UsageSummaryDto recordUsage(@Valid @RequestBody RecordUsageRequest req) {
        return usageService.recordEvent(requireTenant(), req.eventId(), req.metricName(), req.quantity());
    }

    private UUID requireTenant() {
        UUID tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        return tenantId;
    }
}

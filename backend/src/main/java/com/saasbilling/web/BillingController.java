package com.saasbilling.web;

import com.saasbilling.domain.PlanCode;
import com.saasbilling.service.StripeBillingService;
import com.saasbilling.tenant.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/billing")
public class BillingController {

    private final StripeBillingService stripeBillingService;

    public BillingController(StripeBillingService stripeBillingService) {
        this.stripeBillingService = stripeBillingService;
    }

    public record CheckoutRequest(@NotNull PlanCode planCode) {}

    @GetMapping("/subscription")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MEMBER', 'BILLING_VIEWER')")
    public StripeBillingService.SubscriptionDto getSubscription() {
        return stripeBillingService.getSubscription(requireTenant());
    }

    @PostMapping("/checkout-session")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public StripeBillingService.SessionUrlDto createCheckoutSession(@Valid @RequestBody CheckoutRequest req) {
        return stripeBillingService.createCheckoutSession(requireTenant(), req.planCode());
    }

    @PostMapping("/portal-session")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public StripeBillingService.SessionUrlDto createPortalSession() {
        return stripeBillingService.createPortalSession(requireTenant());
    }

    private UUID requireTenant() {
        UUID tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        return tenantId;
    }
}

package com.saasbilling.web;

import com.saasbilling.domain.WebhookEvent;
import com.saasbilling.service.WebhookProcessorService;
import com.saasbilling.tenant.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/webhooks")
public class WebhookAdminController {

    private final WebhookProcessorService webhookProcessorService;

    public WebhookAdminController(WebhookProcessorService webhookProcessorService) {
        this.webhookProcessorService = webhookProcessorService;
    }

    public record SimulateWebhookRequest(
            @NotBlank String eventType,
            String planCode,
            boolean forceFail
    ) {}

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'BILLING_VIEWER')")
    public List<WebhookEvent> listWebhooks() {
        return webhookProcessorService.listRecentEvents();
    }

    @PostMapping("/simulate")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public WebhookProcessorService.IngestResult simulateWebhook(@Valid @RequestBody SimulateWebhookRequest req) {
        UUID tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        String eventId = "evt_sim_" + UUID.randomUUID().toString().substring(0, 12);
        String planMeta = (req.planCode() != null && !req.planCode().isBlank())
                ? ", \"planCode\": \"" + req.planCode() + "\""
                : "";
        String payload = """
                {
                  "id": "%s",
                  "type": "%s",
                  "data": {
                    "object": {
                      "id": "sub_sim_123",
                      "metadata": {
                        "organizationId": "%s",
                        "forceFail": %s%s
                      }
                    }
                  }
                }
                """.formatted(eventId, req.eventType(), tenantId, req.forceFail(), planMeta);
        return webhookProcessorService.ingestStripeWebhook(payload, null, true);
    }

    @PostMapping("/{id}/replay")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public void replayWebhook(@PathVariable UUID id) {
        webhookProcessorService.processEventById(id);
    }
}

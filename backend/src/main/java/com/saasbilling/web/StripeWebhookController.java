package com.saasbilling.web;

import com.saasbilling.service.WebhookProcessorService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/webhooks")
public class StripeWebhookController {

    private final WebhookProcessorService webhookProcessorService;

    public StripeWebhookController(WebhookProcessorService webhookProcessorService) {
        this.webhookProcessorService = webhookProcessorService;
    }

    @PostMapping("/stripe")
    public WebhookProcessorService.IngestResult handleStripeWebhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "Stripe-Signature", required = false) String sigHeader) {
        return webhookProcessorService.ingestStripeWebhook(rawPayload, sigHeader, false);
    }
}

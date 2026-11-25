package com.saasbilling.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.saasbilling.domain.*;
import com.saasbilling.repository.OrganizationRepository;
import com.saasbilling.repository.PlanRepository;
import com.saasbilling.repository.SubscriptionRepository;
import com.saasbilling.repository.WebhookEventRepository;
import com.saasbilling.tenant.TenantContext;
import com.stripe.net.Webhook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class WebhookProcessorService {

    public static final int MAX_RETRIES = 5;

    private final WebhookEventRepository webhookEventRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final OrganizationRepository organizationRepository;
    private final PlanRepository planRepository;
    private final ObjectMapper objectMapper;
    private final String webhookSecret;

    public WebhookProcessorService(WebhookEventRepository webhookEventRepository,
                                   SubscriptionRepository subscriptionRepository,
                                   OrganizationRepository organizationRepository,
                                   PlanRepository planRepository,
                                   ObjectMapper objectMapper,
                                   @Value("${app.stripe.webhook-secret:}") String webhookSecret) {
        this.webhookEventRepository = webhookEventRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.organizationRepository = organizationRepository;
        this.planRepository = planRepository;
        this.objectMapper = objectMapper;
        this.webhookSecret = webhookSecret;
    }

    public record IngestResult(UUID webhookId, String stripeEventId, WebhookStatus status, boolean deduplicated) {}

    @Transactional
    public IngestResult ingestStripeWebhook(String rawPayload, String signatureHeader, boolean devSimulator) {
        TenantContext.setBypassRls(true);
        try {
            if (!devSimulator && webhookSecret != null && !webhookSecret.isBlank()) {
                Webhook.constructEvent(rawPayload, signatureHeader, webhookSecret);
            }

            JsonNode root = objectMapper.readTree(rawPayload);
            String stripeEventId = root.path("id").asText("");
            String eventType = root.path("type").asText("");
            if (stripeEventId.isBlank() || eventType.isBlank()) {
                throw new IllegalArgumentException("Missing Stripe event id or type");
            }

            var existing = webhookEventRepository.findByStripeEventId(stripeEventId);
            if (existing.isPresent()) {
                WebhookEvent ev = existing.get();
                return new IngestResult(ev.getId(), ev.getStripeEventId(), ev.getStatus(), true);
            }

            UUID orgId = resolveOrganizationId(root);
            WebhookEvent event = new WebhookEvent();
            event.setStripeEventId(stripeEventId);
            event.setEventType(eventType);
            event.setOrganizationId(orgId);
            event.setPayload(rawPayload);
            event.setStatus(WebhookStatus.PENDING);
            event = webhookEventRepository.save(event);

            processEventInternal(event);
            return new IngestResult(event.getId(), event.getStripeEventId(), event.getStatus(), false);
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid webhook payload or signature: " + ex.getMessage(), ex);
        } finally {
            TenantContext.setBypassRls(false);
        }
    }

    @Transactional
    public void processEventById(UUID webhookId) {
        TenantContext.setBypassRls(true);
        try {
            WebhookEvent event = webhookEventRepository.findById(webhookId)
                    .orElseThrow(() -> new IllegalArgumentException("Webhook event not found"));
            processEventInternal(event);
        } finally {
            TenantContext.setBypassRls(false);
        }
    }

    @Transactional(readOnly = true)
    public List<WebhookEvent> listRecentEvents() {
        return webhookEventRepository.findTop50ByOrderByCreatedAtDesc();
    }

    private void processEventInternal(WebhookEvent event) {
        try {
            JsonNode root = objectMapper.readTree(event.getPayload());
            if (root.path("data").path("object").path("metadata").path("forceFail").asBoolean(false)
                    && event.getRetryCount() == 0) {
                throw new IllegalStateException("Simulated transient webhook failure");
            }

            UUID orgId = event.getOrganizationId() != null ? event.getOrganizationId() : resolveOrganizationId(root);
            if (orgId == null) {
                throw new IllegalStateException("Unable to resolve organizationId for webhook " + event.getStripeEventId());
            }

            Subscription sub = subscriptionRepository.findByOrganizationId(orgId)
                    .orElseThrow(() -> new IllegalStateException("Subscription not found for org " + orgId));

            switch (event.getEventType()) {
                case "invoice.paid" -> {
                    sub.setStatus(SubscriptionStatus.ACTIVE);
                    sub.setGracePeriodEndsAt(null);
                    sub.setUpdatedAt(Instant.now());
                    subscriptionRepository.save(sub);
                }
                case "invoice.payment_failed" -> {
                    sub.setStatus(SubscriptionStatus.GRACE_PERIOD);
                    sub.setGracePeriodEndsAt(Instant.now().plus(7, ChronoUnit.DAYS));
                    sub.setUpdatedAt(Instant.now());
                    subscriptionRepository.save(sub);
                }
                case "customer.subscription.updated" -> {
                    String planCodeStr = root.path("data").path("object").path("metadata").path("planCode").asText("");
                    if (!planCodeStr.isBlank()) {
                        Plan plan = planRepository.findByCode(PlanCode.valueOf(planCodeStr))
                                .orElseThrow(() -> new IllegalArgumentException("Unknown planCode: " + planCodeStr));
                        sub.setPlan(plan);
                    }
                    String stripeSubId = root.path("data").path("object").path("id").asText(null);
                    if (stripeSubId != null) {
                        sub.setStripeSubscriptionId(stripeSubId);
                    }
                    sub.setStatus(SubscriptionStatus.ACTIVE);
                    sub.setGracePeriodEndsAt(null);
                    sub.setUpdatedAt(Instant.now());
                    subscriptionRepository.save(sub);
                }
                default -> {
                    // Acknowledge unhandled event types idempotently
                }
            }

            event.setStatus(WebhookStatus.PROCESSED);
            event.setProcessedAt(Instant.now());
            event.setNextRetryAt(null);
            event.setLastError(null);
            webhookEventRepository.save(event);
        } catch (Exception ex) {
            int nextCount = event.getRetryCount() + 1;
            event.setRetryCount(nextCount);
            event.setLastError(ex.getMessage());
            if (nextCount >= MAX_RETRIES) {
                event.setStatus(WebhookStatus.DEAD_LETTER);
                event.setNextRetryAt(null);
            } else {
                event.setStatus(WebhookStatus.FAILED);
                long backoffSeconds = (long) Math.pow(2, nextCount) * 15L;
                event.setNextRetryAt(Instant.now().plusSeconds(backoffSeconds));
            }
            webhookEventRepository.save(event);
        }
    }

    private UUID resolveOrganizationId(JsonNode root) {
        JsonNode obj = root.path("data").path("object");
        String metaOrg = obj.path("metadata").path("organizationId").asText("");
        if (!metaOrg.isBlank()) {
            return UUID.fromString(metaOrg);
        }
        String customerId = obj.path("customer").asText("");
        if (!customerId.isBlank()) {
            return organizationRepository.findByStripeCustomerId(customerId)
                    .map(Organization::getId)
                    .orElse(null);
        }
        return null;
    }
}

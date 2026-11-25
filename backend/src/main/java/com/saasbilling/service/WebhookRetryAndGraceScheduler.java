package com.saasbilling.service;

import com.saasbilling.domain.*;
import com.saasbilling.repository.PlanRepository;
import com.saasbilling.repository.SubscriptionRepository;
import com.saasbilling.repository.WebhookEventRepository;
import com.saasbilling.tenant.TenantContext;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Component
public class WebhookRetryAndGraceScheduler {

    private final WebhookEventRepository webhookEventRepository;
    private final WebhookProcessorService webhookProcessorService;
    private final SubscriptionRepository subscriptionRepository;
    private final PlanRepository planRepository;

    public WebhookRetryAndGraceScheduler(WebhookEventRepository webhookEventRepository,
                                         WebhookProcessorService webhookProcessorService,
                                         SubscriptionRepository subscriptionRepository,
                                         PlanRepository planRepository) {
        this.webhookEventRepository = webhookEventRepository;
        this.webhookProcessorService = webhookProcessorService;
        this.subscriptionRepository = subscriptionRepository;
        this.planRepository = planRepository;
    }

    @Scheduled(fixedDelay = 15000)
    public void processRetries() {
        List<WebhookEvent> due = webhookEventRepository
                .findAllByStatusAndNextRetryAtBefore(WebhookStatus.FAILED, Instant.now());
        for (WebhookEvent event : due) {
            webhookProcessorService.processEventById(event.getId());
        }
    }

    @Scheduled(fixedDelay = 60000)
    @Transactional
    public void downgradeExpiredGracePeriods() {
        TenantContext.setBypassRls(true);
        try {
            List<Subscription> expired = subscriptionRepository
                    .findAllByStatusAndGracePeriodEndsAtBefore(SubscriptionStatus.GRACE_PERIOD, Instant.now());
            if (expired.isEmpty()) {
                return;
            }
            Plan freePlan = planRepository.findByCode(PlanCode.FREE)
                    .orElseThrow(() -> new IllegalStateException("FREE plan not found"));
            for (Subscription sub : expired) {
                sub.setPlan(freePlan);
                sub.setStatus(SubscriptionStatus.ACTIVE);
                sub.setGracePeriodEndsAt(null);
                sub.setStripeSubscriptionId(null);
                sub.setUpdatedAt(Instant.now());
                subscriptionRepository.save(sub);
            }
        } finally {
            TenantContext.setBypassRls(false);
        }
    }
}

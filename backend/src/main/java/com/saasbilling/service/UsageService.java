package com.saasbilling.service;

import com.saasbilling.domain.PlanCode;
import com.saasbilling.domain.Subscription;
import com.saasbilling.domain.SubscriptionStatus;
import com.saasbilling.domain.UsageEvent;
import com.saasbilling.repository.SubscriptionRepository;
import com.saasbilling.repository.UsageEventRepository;
import com.saasbilling.web.QuotaExceededException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class UsageService {

    private final UsageEventRepository usageEventRepository;
    private final SubscriptionRepository subscriptionRepository;

    public UsageService(UsageEventRepository usageEventRepository,
                        SubscriptionRepository subscriptionRepository) {
        this.usageEventRepository = usageEventRepository;
        this.subscriptionRepository = subscriptionRepository;
    }

    public record UsageEventDto(UUID id, String eventId, String metricName, long quantity, Instant recordedAt) {}

    public record UsageSummaryDto(
            PlanCode planCode,
            SubscriptionStatus subscriptionStatus,
            long usedEvents,
            long monthlyLimit,
            long remainingEvents,
            boolean deduplicated,
            List<UsageEventDto> recentEvents
    ) {}

    @Transactional
    public UsageSummaryDto recordEvent(UUID orgId, String eventId, String metricName, long quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be > 0");
        }
        Subscription sub = subscriptionRepository.findByOrganizationId(orgId)
                .orElseThrow(() -> new IllegalStateException("Subscription not found"));

        var existing = usageEventRepository.findByOrganizationIdAndEventId(orgId, eventId);
        if (existing.isPresent()) {
            return buildSummary(orgId, sub, true);
        }

        long currentUsage = usageEventRepository.sumQuantityForPeriod(
                orgId, sub.getCurrentPeriodStart(), sub.getCurrentPeriodEnd());
        long limit = sub.getPlan().getMonthlyEventLimit();

        if (currentUsage + quantity > limit) {
            throw new QuotaExceededException(
                    "Monthly quota exceeded (" + currentUsage + "/" + limit + "). Upgrade plan to continue.");
        }

        UsageEvent event = new UsageEvent();
        event.setOrganizationId(orgId);
        event.setEventId(eventId);
        event.setMetricName(metricName);
        event.setQuantity(quantity);
        usageEventRepository.save(event);

        return buildSummary(orgId, sub, false);
    }

    @Transactional(readOnly = true)
    public UsageSummaryDto getSummary(UUID orgId) {
        Subscription sub = subscriptionRepository.findByOrganizationId(orgId)
                .orElseThrow(() -> new IllegalStateException("Subscription not found"));
        return buildSummary(orgId, sub, false);
    }

    private UsageSummaryDto buildSummary(UUID orgId, Subscription sub, boolean deduplicated) {
        long used = usageEventRepository.sumQuantityForPeriod(
                orgId, sub.getCurrentPeriodStart(), sub.getCurrentPeriodEnd());
        long limit = sub.getPlan().getMonthlyEventLimit();
        long remaining = Math.max(0, limit - used);
        List<UsageEventDto> recent = usageEventRepository.findTop20ByOrganizationIdOrderByRecordedAtDesc(orgId).stream()
                .map(e -> new UsageEventDto(e.getId(), e.getEventId(), e.getMetricName(), e.getQuantity(), e.getRecordedAt()))
                .toList();
        return new UsageSummaryDto(
                sub.getPlan().getCode(),
                sub.getStatus(),
                used,
                limit,
                remaining,
                deduplicated,
                recent
        );
    }
}

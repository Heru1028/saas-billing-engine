package com.saasbilling;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.saasbilling.domain.*;
import com.saasbilling.repository.*;
import com.saasbilling.service.UsageService;
import com.saasbilling.service.WebhookProcessorService;
import com.saasbilling.web.QuotaExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WebhookAndUsageUnitTest {

    @Mock UsageEventRepository usageEventRepository;
    @Mock SubscriptionRepository subscriptionRepository;
    @Mock WebhookEventRepository webhookEventRepository;
    @Mock OrganizationRepository organizationRepository;
    @Mock PlanRepository planRepository;

    private UsageService usageService;
    private WebhookProcessorService webhookProcessorService;

    @BeforeEach
    void setUp() {
        usageService = new UsageService(usageEventRepository, subscriptionRepository);
        webhookProcessorService = new WebhookProcessorService(
                webhookEventRepository,
                subscriptionRepository,
                organizationRepository,
                planRepository,
                new ObjectMapper(),
                ""
        );
    }

    @Test
    void recordEventDeduplicatesAndEnforcesQuota() throws Exception {
        UUID orgId = UUID.randomUUID();
        Plan freePlan = new Plan();
        var limitField = Plan.class.getDeclaredField("monthlyEventLimit");
        limitField.setAccessible(true);
        limitField.set(freePlan, 100L);
        var codeField = Plan.class.getDeclaredField("code");
        codeField.setAccessible(true);
        codeField.set(freePlan, PlanCode.FREE);

        Subscription sub = new Subscription();
        sub.setPlan(freePlan);
        sub.setStatus(SubscriptionStatus.ACTIVE);

        when(subscriptionRepository.findByOrganizationId(orgId)).thenReturn(Optional.of(sub));
        when(usageEventRepository.findByOrganizationIdAndEventId(orgId, "evt-dup"))
                .thenReturn(Optional.of(new UsageEvent()));
        when(usageEventRepository.sumQuantityForPeriod(eq(orgId), any(), any())).thenReturn(80L);
        when(usageEventRepository.findTop20ByOrganizationIdOrderByRecordedAtDesc(orgId)).thenReturn(List.of());

        var dup = usageService.recordEvent(orgId, "evt-dup", "api_calls", 50);
        assertThat(dup.deduplicated()).isTrue();
        verify(usageEventRepository, never()).save(any());

        when(usageEventRepository.findByOrganizationIdAndEventId(orgId, "evt-over"))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> usageService.recordEvent(orgId, "evt-over", "api_calls", 30))
                .isInstanceOf(QuotaExceededException.class);
    }

    @Test
    void webhookPaymentFailedTransitionsToGracePeriod() {
        UUID orgId = UUID.randomUUID();
        Subscription sub = new Subscription();
        sub.setStatus(SubscriptionStatus.ACTIVE);

        when(webhookEventRepository.findByStripeEventId("evt_fail_1")).thenReturn(Optional.empty());
        when(webhookEventRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(subscriptionRepository.findByOrganizationId(orgId)).thenReturn(Optional.of(sub));

        String payload = """
                {
                  "id": "evt_fail_1",
                  "type": "invoice.payment_failed",
                  "data": { "object": { "id": "in_123", "metadata": { "organizationId": "%s" } } }
                }
                """.formatted(orgId);

        var res = webhookProcessorService.ingestStripeWebhook(payload, null, true);
        assertThat(res.status()).isEqualTo(WebhookStatus.PROCESSED);
        assertThat(sub.getStatus()).isEqualTo(SubscriptionStatus.GRACE_PERIOD);
        assertThat(sub.getGracePeriodEndsAt()).isAfter(Instant.now());
    }
}

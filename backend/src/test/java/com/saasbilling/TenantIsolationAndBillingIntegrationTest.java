package com.saasbilling;

import com.saasbilling.domain.PlanCode;
import com.saasbilling.domain.Subscription;
import com.saasbilling.domain.SubscriptionStatus;
import com.saasbilling.domain.WebhookStatus;
import com.saasbilling.repository.SubscriptionRepository;
import com.saasbilling.service.AuthService;
import com.saasbilling.service.UsageService;
import com.saasbilling.service.WebhookProcessorService;
import com.saasbilling.service.WebhookRetryAndGraceScheduler;
import com.saasbilling.tenant.TenantContext;
import com.saasbilling.web.QuotaExceededException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class TenantIsolationAndBillingIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired AuthService authService;
    @Autowired UsageService usageService;
    @Autowired WebhookProcessorService webhookProcessorService;
    @Autowired WebhookRetryAndGraceScheduler scheduler;
    @Autowired SubscriptionRepository subscriptionRepository;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired TransactionTemplate transactionTemplate;

    @AfterEach
    void cleanupContext() {
        TenantContext.clear();
    }

    @Test
    void rlsIsolatesUsageEventsAcrossTenants() {
        var orgA = authService.register("alice@orga.com", "Password123!", "Alice", "Org A")
                .organizations().get(0).organizationId();
        var orgB = authService.register("bob@orgb.com", "Password123!", "Bob", "Org B")
                .organizations().get(0).organizationId();

        TenantContext.setTenantId(orgA);
        usageService.recordEvent(orgA, "evt-a-1", "api_calls", 10);

        TenantContext.setTenantId(orgB);
        usageService.recordEvent(orgB, "evt-b-1", "api_calls", 25);

        // Query as non-superuser app_user with Org A context: must only see Org A's 1 row
        Integer countForOrgA = transactionTemplate.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE app_user");
            jdbcTemplate.queryForObject("SELECT set_config('app.bypass_rls', 'off', true)", String.class);
            jdbcTemplate.queryForObject("SELECT set_config('app.current_tenant_id', ?, true)", String.class, orgA.toString());
            return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM usage_events", Integer.class);
        });
        assertThat(countForOrgA).isEqualTo(1);

        // Query as non-superuser app_user with no tenant set: fail-closed -> 0 rows
        Integer countWithNoTenant = transactionTemplate.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE app_user");
            jdbcTemplate.queryForObject("SELECT set_config('app.bypass_rls', 'off', true)", String.class);
            jdbcTemplate.queryForObject("SELECT set_config('app.current_tenant_id', '', true)", String.class);
            return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM usage_events", Integer.class);
        });
        assertThat(countWithNoTenant).isEqualTo(0);
    }

    @Test
    void usageMeteringIsIdempotentAndEnforcesPlanQuota() {
        UUID orgId = authService.register("quota@org.com", "Password123!", "Quota User", "Quota Org")
                .organizations().get(0).organizationId();
        TenantContext.setTenantId(orgId);

        var first = usageService.recordEvent(orgId, "req-1", "api_calls", 600);
        assertThat(first.usedEvents()).isEqualTo(600);
        assertThat(first.deduplicated()).isFalse();

        // Duplicate eventId should not double-count
        var duplicate = usageService.recordEvent(orgId, "req-1", "api_calls", 600);
        assertThat(duplicate.usedEvents()).isEqualTo(600);
        assertThat(duplicate.deduplicated()).isTrue();

        // Exceeding 1000 FREE limit should throw QuotaExceededException
        assertThatThrownBy(() -> usageService.recordEvent(orgId, "req-2", "api_calls", 500))
                .isInstanceOf(QuotaExceededException.class);
    }

    @Test
    void webhookStateMachineHandlesIdempotencyRetriesAndGracePeriodDowngrade() {
        UUID orgId = authService.register("billing@org.com", "Password123!", "Billing User", "Billing Org")
                .organizations().get(0).organizationId();

        // Upgrade to PRO via webhook
        String upgradePayload = """
                {
                  "id": "evt_upgrade_1",
                  "type": "customer.subscription.updated",
                  "data": { "object": { "id": "sub_123", "metadata": { "organizationId": "%s", "planCode": "PRO" } } }
                }
                """.formatted(orgId);
        var upgradeResult = webhookProcessorService.ingestStripeWebhook(upgradePayload, null, true);
        assertThat(upgradeResult.status()).isEqualTo(WebhookStatus.PROCESSED);

        // Payment failure -> GRACE_PERIOD
        String failPayload = """
                {
                  "id": "evt_fail_1",
                  "type": "invoice.payment_failed",
                  "data": { "object": { "id": "in_123", "metadata": { "organizationId": "%s" } } }
                }
                """.formatted(orgId);
        var failResult = webhookProcessorService.ingestStripeWebhook(failPayload, null, true);
        assertThat(failResult.status()).isEqualTo(WebhookStatus.PROCESSED);

        // Duplicate webhook is deduplicated
        var dupResult = webhookProcessorService.ingestStripeWebhook(failPayload, null, true);
        assertThat(dupResult.deduplicated()).isTrue();

        // Expire grace period and verify automatic downgrade to FREE
        TenantContext.setBypassRls(true);
        Subscription sub = subscriptionRepository.findByOrganizationId(orgId).orElseThrow();
        assertThat(sub.getPlan().getCode()).isEqualTo(PlanCode.PRO);
        assertThat(sub.getStatus()).isEqualTo(SubscriptionStatus.GRACE_PERIOD);
        sub.setGracePeriodEndsAt(Instant.now().minus(1, ChronoUnit.HOURS));
        subscriptionRepository.save(sub);
        TenantContext.clear();

        scheduler.downgradeExpiredGracePeriods();

        TenantContext.setBypassRls(true);
        Subscription downgraded = subscriptionRepository.findByOrganizationId(orgId).orElseThrow();
        assertThat(downgraded.getPlan().getCode()).isEqualTo(PlanCode.FREE);
        assertThat(downgraded.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        TenantContext.clear();

        // Force-fail webhook -> FAILED on first attempt, PROCESSED on replay
        String transientFailPayload = """
                {
                  "id": "evt_transient_1",
                  "type": "invoice.paid",
                  "data": { "object": { "id": "in_999", "metadata": { "organizationId": "%s", "forceFail": true } } }
                }
                """.formatted(orgId);
        var transientResult = webhookProcessorService.ingestStripeWebhook(transientFailPayload, null, true);
        assertThat(transientResult.status()).isEqualTo(WebhookStatus.FAILED);

        webhookProcessorService.processEventById(transientResult.webhookId());
        var events = webhookProcessorService.listRecentEvents();
        assertThat(events).anyMatch(e -> e.getStripeEventId().equals("evt_transient_1")
                && e.getStatus() == WebhookStatus.PROCESSED);
    }
}

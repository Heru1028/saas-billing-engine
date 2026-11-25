package com.saasbilling.service;

import com.saasbilling.domain.*;
import com.saasbilling.repository.OrganizationRepository;
import com.saasbilling.repository.PlanRepository;
import com.saasbilling.repository.SubscriptionRepository;
import com.stripe.Stripe;
import com.stripe.model.Customer;
import com.stripe.model.checkout.Session;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.checkout.SessionCreateParams;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
public class StripeBillingService {

    private final SubscriptionRepository subscriptionRepository;
    private final OrganizationRepository organizationRepository;
    private final PlanRepository planRepository;
    private final String stripeSecretKey;
    private final String pricePro;
    private final String priceEnterprise;
    private final String frontendUrl;

    public StripeBillingService(
            SubscriptionRepository subscriptionRepository,
            OrganizationRepository organizationRepository,
            PlanRepository planRepository,
            @Value("${app.stripe.secret-key:}") String stripeSecretKey,
            @Value("${app.stripe.price-pro:price_pro_placeholder}") String pricePro,
            @Value("${app.stripe.price-enterprise:price_enterprise_placeholder}") String priceEnterprise,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl) {
        this.subscriptionRepository = subscriptionRepository;
        this.organizationRepository = organizationRepository;
        this.planRepository = planRepository;
        this.stripeSecretKey = stripeSecretKey;
        this.pricePro = pricePro;
        this.priceEnterprise = priceEnterprise;
        this.frontendUrl = frontendUrl;
    }

    public record SubscriptionDto(
            UUID organizationId,
            PlanCode planCode,
            String planName,
            int monthlyPriceCents,
            long monthlyEventLimit,
            SubscriptionStatus status,
            Instant gracePeriodEndsAt,
            Instant currentPeriodEnd,
            boolean stripeConfigured
    ) {}

    public record SessionUrlDto(String mode, String url) {}

    @Transactional(readOnly = true)
    public SubscriptionDto getSubscription(UUID orgId) {
        Subscription sub = subscriptionRepository.findByOrganizationId(orgId)
                .orElseThrow(() -> new IllegalStateException("Subscription not found"));
        return new SubscriptionDto(
                orgId,
                sub.getPlan().getCode(),
                sub.getPlan().getName(),
                sub.getPlan().getMonthlyPriceCents(),
                sub.getPlan().getMonthlyEventLimit(),
                sub.getStatus(),
                sub.getGracePeriodEndsAt(),
                sub.getCurrentPeriodEnd(),
                isStripeConfigured()
        );
    }

    @Transactional
    public SessionUrlDto createCheckoutSession(UUID orgId, PlanCode targetPlan) {
        if (targetPlan == PlanCode.FREE) {
            throw new IllegalArgumentException("Use downgrade/cancel for FREE plan");
        }

        if (!isStripeConfigured()) {
            // Dev simulator mode: upgrade immediately so local demos work without Stripe keys
            Subscription sub = subscriptionRepository.findByOrganizationId(orgId)
                    .orElseThrow(() -> new IllegalStateException("Subscription not found"));
            Plan plan = planRepository.findByCode(targetPlan)
                    .orElseThrow(() -> new IllegalArgumentException("Plan not found: " + targetPlan));
            sub.setPlan(plan);
            sub.setStatus(SubscriptionStatus.ACTIVE);
            sub.setGracePeriodEndsAt(null);
            sub.setUpdatedAt(Instant.now());
            subscriptionRepository.save(sub);
            return new SessionUrlDto("SIMULATOR", frontendUrl + "/billing?checkout=simulated&plan=" + targetPlan);
        }

        try {
            Stripe.apiKey = stripeSecretKey;
            Organization org = organizationRepository.findById(orgId)
                    .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
            if (org.getStripeCustomerId() == null || org.getStripeCustomerId().isBlank()) {
                Customer customer = Customer.create(CustomerCreateParams.builder()
                        .setName(org.getName())
                        .putMetadata("organizationId", org.getId().toString())
                        .build());
                org.setStripeCustomerId(customer.getId());
                organizationRepository.save(org);
            }

            String priceId = targetPlan == PlanCode.PRO ? pricePro : priceEnterprise;
            SessionCreateParams params = SessionCreateParams.builder()
                    .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                    .setCustomer(org.getStripeCustomerId())
                    .setSuccessUrl(frontendUrl + "/billing?checkout=success")
                    .setCancelUrl(frontendUrl + "/billing?checkout=canceled")
                    .putMetadata("organizationId", org.getId().toString())
                    .putMetadata("planCode", targetPlan.name())
                    .addLineItem(SessionCreateParams.LineItem.builder()
                            .setPrice(priceId)
                            .setQuantity(1L)
                            .build())
                    .build();

            Session session = Session.create(params);
            return new SessionUrlDto("STRIPE", session.getUrl());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to create Stripe Checkout session: " + ex.getMessage(), ex);
        }
    }

    @Transactional(readOnly = true)
    public SessionUrlDto createPortalSession(UUID orgId) {
        if (!isStripeConfigured()) {
            return new SessionUrlDto("SIMULATOR", frontendUrl + "/billing?portal=simulated");
        }
        try {
            Stripe.apiKey = stripeSecretKey;
            Organization org = organizationRepository.findById(orgId)
                    .orElseThrow(() -> new IllegalArgumentException("Organization not found"));
            if (org.getStripeCustomerId() == null) {
                throw new IllegalStateException("No Stripe customer linked to organization");
            }
            var params = com.stripe.param.billingportal.SessionCreateParams.builder()
                    .setCustomer(org.getStripeCustomerId())
                    .setReturnUrl(frontendUrl + "/billing")
                    .build();
            var session = com.stripe.model.billingportal.Session.create(params);
            return new SessionUrlDto("STRIPE", session.getUrl());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to create Stripe Portal session: " + ex.getMessage(), ex);
        }
    }

    private boolean isStripeConfigured() {
        return stripeSecretKey != null && !stripeSecretKey.isBlank();
    }
}

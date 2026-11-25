package com.saasbilling.repository;

import com.saasbilling.domain.Subscription;
import com.saasbilling.domain.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    Optional<Subscription> findByOrganizationId(UUID organizationId);
    Optional<Subscription> findByStripeSubscriptionId(String stripeSubscriptionId);
    List<Subscription> findAllByStatusAndGracePeriodEndsAtBefore(SubscriptionStatus status, Instant cutoff);
}

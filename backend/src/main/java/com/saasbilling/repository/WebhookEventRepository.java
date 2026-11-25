package com.saasbilling.repository;

import com.saasbilling.domain.WebhookEvent;
import com.saasbilling.domain.WebhookStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    Optional<WebhookEvent> findByStripeEventId(String stripeEventId);
    List<WebhookEvent> findAllByStatusAndNextRetryAtBefore(WebhookStatus status, Instant now);
    List<WebhookEvent> findTop50ByOrderByCreatedAtDesc();
}

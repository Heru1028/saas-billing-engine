package com.saasbilling.repository;

import com.saasbilling.domain.UsageEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UsageEventRepository extends JpaRepository<UsageEvent, UUID> {
    Optional<UsageEvent> findByOrganizationIdAndEventId(UUID organizationId, String eventId);

    @Query("SELECT COALESCE(SUM(u.quantity), 0) FROM UsageEvent u WHERE u.organizationId = :orgId AND u.recordedAt >= :from AND u.recordedAt < :to")
    long sumQuantityForPeriod(UUID orgId, Instant from, Instant to);

    List<UsageEvent> findTop20ByOrganizationIdOrderByRecordedAtDesc(UUID organizationId);
}

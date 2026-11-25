package com.saasbilling.repository;

import com.saasbilling.domain.Plan;
import com.saasbilling.domain.PlanCode;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface PlanRepository extends JpaRepository<Plan, UUID> {
    Optional<Plan> findByCode(PlanCode code);
    Optional<Plan> findByStripePriceId(String stripePriceId);
}

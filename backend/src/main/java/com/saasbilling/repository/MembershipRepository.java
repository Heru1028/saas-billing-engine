package com.saasbilling.repository;

import com.saasbilling.domain.Membership;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {
    @Query("SELECT m FROM Membership m JOIN FETCH m.organization WHERE m.user.id = :userId")
    List<Membership> findAllByUserIdWithOrg(UUID userId);

    @Query("SELECT m FROM Membership m JOIN FETCH m.user WHERE m.organization.id = :orgId")
    List<Membership> findAllByOrganizationIdWithUser(UUID orgId);

    Optional<Membership> findByOrganizationIdAndUserId(UUID organizationId, UUID userId);
}

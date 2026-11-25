package com.saasbilling.service;

import com.saasbilling.domain.Membership;
import com.saasbilling.domain.Organization;
import com.saasbilling.domain.Role;
import com.saasbilling.domain.User;
import com.saasbilling.repository.MembershipRepository;
import com.saasbilling.repository.OrganizationRepository;
import com.saasbilling.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class TeamService {

    private final MembershipRepository membershipRepository;
    private final OrganizationRepository organizationRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public TeamService(MembershipRepository membershipRepository,
                       OrganizationRepository organizationRepository,
                       UserRepository userRepository,
                       PasswordEncoder passwordEncoder) {
        this.membershipRepository = membershipRepository;
        this.organizationRepository = organizationRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public record MemberDto(UUID membershipId, UUID userId, String email, String fullName, Role role) {}

    @Transactional(readOnly = true)
    public List<MemberDto> listMembers(UUID orgId) {
        return membershipRepository.findAllByOrganizationIdWithUser(orgId).stream()
                .map(m -> new MemberDto(
                        m.getId(),
                        m.getUser().getId(),
                        m.getUser().getEmail(),
                        m.getUser().getFullName(),
                        m.getRole()))
                .toList();
    }

    @Transactional
    public MemberDto addMember(UUID orgId, String email, String fullName, Role role) {
        Organization org = organizationRepository.findById(orgId)
                .orElseThrow(() -> new IllegalArgumentException("Organization not found"));

        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(normalizedEmail).orElseGet(() -> {
            User u = new User();
            u.setEmail(normalizedEmail);
            u.setFullName(fullName.trim());
            u.setPasswordHash(passwordEncoder.encode("TempPass123!"));
            return userRepository.save(u);
        });

        if (membershipRepository.findByOrganizationIdAndUserId(orgId, user.getId()).isPresent()) {
            throw new IllegalStateException("User is already a member of this organization");
        }

        Membership membership = new Membership();
        membership.setOrganization(org);
        membership.setUser(user);
        membership.setRole(role);
        membership = membershipRepository.save(membership);

        return new MemberDto(membership.getId(), user.getId(), user.getEmail(), user.getFullName(), membership.getRole());
    }

    @Transactional
    public MemberDto updateRole(UUID orgId, UUID membershipId, Role newRole) {
        Membership membership = membershipRepository.findById(membershipId)
                .filter(m -> m.getOrganization().getId().equals(orgId))
                .orElseThrow(() -> new IllegalArgumentException("Membership not found"));
        membership.setRole(newRole);
        membership = membershipRepository.save(membership);
        return new MemberDto(
                membership.getId(),
                membership.getUser().getId(),
                membership.getUser().getEmail(),
                membership.getUser().getFullName(),
                membership.getRole());
    }
}

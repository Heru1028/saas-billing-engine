package com.saasbilling.service;

import com.saasbilling.domain.*;
import com.saasbilling.repository.*;
import com.saasbilling.security.JwtService;
import com.saasbilling.tenant.TenantContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipRepository membershipRepository;
    private final PlanRepository planRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository,
                       OrganizationRepository organizationRepository,
                       MembershipRepository membershipRepository,
                       PlanRepository planRepository,
                       SubscriptionRepository subscriptionRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.userRepository = userRepository;
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.planRepository = planRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    public record OrgMembershipDto(UUID organizationId, String organizationName, String slug, Role role) {}
    public record AuthResult(String token, UUID userId, String email, String fullName, List<OrgMembershipDto> organizations) {}

    @Transactional
    public AuthResult register(String email, String password, String fullName, String organizationName) {
        TenantContext.setBypassRls(true);
        try {
            String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
            if (userRepository.existsByEmail(normalizedEmail)) {
                throw new IllegalStateException("Email is already registered");
            }

            User user = new User();
            user.setEmail(normalizedEmail);
            user.setPasswordHash(passwordEncoder.encode(password));
            user.setFullName(fullName.trim());
            user = userRepository.save(user);

            String baseSlug = organizationName.trim().toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", "-")
                    .replaceAll("^-|-$", "");
            if (baseSlug.isEmpty()) {
                baseSlug = "org";
            }
            String slug = baseSlug + "-" + UUID.randomUUID().toString().substring(0, 6);

            Organization org = new Organization();
            org.setName(organizationName.trim());
            org.setSlug(slug);
            org = organizationRepository.save(org);

            Membership membership = new Membership();
            membership.setOrganization(org);
            membership.setUser(user);
            membership.setRole(Role.OWNER);
            membershipRepository.save(membership);

            Plan freePlan = planRepository.findByCode(PlanCode.FREE)
                    .orElseThrow(() -> new IllegalStateException("FREE plan not seeded"));

            Subscription subscription = new Subscription();
            subscription.setOrganization(org);
            subscription.setPlan(freePlan);
            subscription.setStatus(SubscriptionStatus.ACTIVE);
            subscriptionRepository.save(subscription);

            String token = jwtService.generateToken(user.getId(), user.getEmail());
            return new AuthResult(
                    token,
                    user.getId(),
                    user.getEmail(),
                    user.getFullName(),
                    List.of(new OrgMembershipDto(org.getId(), org.getName(), org.getSlug(), Role.OWNER))
            );
        } finally {
            TenantContext.setBypassRls(false);
        }
    }

    @Transactional(readOnly = true)
    public AuthResult login(String email, String password) {
        TenantContext.setBypassRls(true);
        try {
            String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
            User user = userRepository.findByEmail(normalizedEmail)
                    .orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));

            if (!passwordEncoder.matches(password, user.getPasswordHash())) {
                throw new IllegalArgumentException("Invalid email or password");
            }

            List<OrgMembershipDto> orgs = membershipRepository.findAllByUserIdWithOrg(user.getId()).stream()
                    .map(m -> new OrgMembershipDto(
                            m.getOrganization().getId(),
                            m.getOrganization().getName(),
                            m.getOrganization().getSlug(),
                            m.getRole()))
                    .toList();

            String token = jwtService.generateToken(user.getId(), user.getEmail());
            return new AuthResult(token, user.getId(), user.getEmail(), user.getFullName(), orgs);
        } finally {
            TenantContext.setBypassRls(false);
        }
    }
}

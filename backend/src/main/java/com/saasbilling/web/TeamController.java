package com.saasbilling.web;

import com.saasbilling.domain.Role;
import com.saasbilling.service.TeamService;
import com.saasbilling.tenant.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/team")
public class TeamController {

    private final TeamService teamService;

    public TeamController(TeamService teamService) {
        this.teamService = teamService;
    }

    public record InviteMemberRequest(
            @NotBlank @Email String email,
            @NotBlank String fullName,
            @NotNull Role role
    ) {}

    public record UpdateRoleRequest(@NotNull Role role) {}

    @GetMapping("/members")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MEMBER', 'BILLING_VIEWER')")
    public List<TeamService.MemberDto> listMembers() {
        return teamService.listMembers(requireTenant());
    }

    @PostMapping("/members")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public TeamService.MemberDto addMember(@Valid @RequestBody InviteMemberRequest req) {
        return teamService.addMember(requireTenant(), req.email(), req.fullName(), req.role());
    }

    @PatchMapping("/members/{membershipId}")
    @PreAuthorize("hasRole('OWNER')")
    public TeamService.MemberDto updateRole(@PathVariable UUID membershipId,
                                            @Valid @RequestBody UpdateRoleRequest req) {
        return teamService.updateRole(requireTenant(), membershipId, req.role());
    }

    private UUID requireTenant() {
        UUID tenantId = TenantContext.getTenantId();
        if (tenantId == null) {
            throw new IllegalArgumentException("X-Tenant-Id header is required");
        }
        return tenantId;
    }
}

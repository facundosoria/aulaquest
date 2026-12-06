package com.utn.socialnotifications.notifications.iagovernance.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.GovernanceRoles;
import com.utn.socialnotifications.notifications.iagovernance.dto.IaGovernanceAlertsResponse;
import com.utn.socialnotifications.notifications.iagovernance.service.IaGovernanceAlertQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Consultation API of AI-governance alerts for docentes and admins (G02 HU2/6, T05).
 *
 * <p>Access is restricted to the DOCENTE and ADMIN roles: the story is explicit that students must
 * not see these alerts nor the algorithmic-governance panels. A docente only ever sees the alerts
 * addressed to them, while an ADMIN has global visibility and may filter by course.
 */
@RestController
@RequestMapping("${app.api.private-path}/ia-governance/alerts")
@Tag(name = "AI governance", description = "Governance and calibration alerts for docentes and admins")
@SuppressWarnings("PMD.CommentSize")
public class IaGovernanceAlertController {

    /**
     * Name of the course filter on the wire.
     *
     * <p>Snake case, like every contract of this platform. Jackson rewrites JSON bodies, not query
     * strings, so a parameter carries its own casing and the console sends it as {@code course_id}.
     * Binding {@code courseId} here would leave it unmatched and silently answer unfiltered.
     */
    private static final String COURSE_FILTER = "course_id";

    /** Authority granted to platform administrators. */
    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    /** Alert consultation. */
    private final IaGovernanceAlertQueryService queryService;

    /**
     * Creates the controller.
     *
     * @param service alert consultation.
     */
    public IaGovernanceAlertController(final IaGovernanceAlertQueryService service) {
        this.queryService = service;
    }

    /**
     * Lists the governance alerts visible to the caller, newest first.
     *
     * @param principal authenticated caller.
     * @param authentication granted authorities of the caller.
     * @param courseId optional course filter, honoured only for admins.
     * @param pageable pagination parameters.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @return the alerts visible to the caller.
     */
    @GetMapping
    @Operation(summary = "List the AI-governance alerts visible to the caller")
    @RequirePermission(value = "notifications.ia-governance.read",
            legacyRoles = {"ADMIN", GovernanceRoles.DOCENTE_PERMISSION_ROLE})
    public IaGovernanceAlertsResponse list(@AuthenticationPrincipal final GatewayPrincipal principal,
                                           final Authentication authentication,
                                           @RequestParam(name = COURSE_FILTER, required = false) final UUID courseId,
                                           @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC)
                                           final Pageable pageable,
                                           @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                   required = false) final UUID organizationId) {
        requireUser(principal);
        return queryService.list(requireOrganizationId(organizationId), callerId(principal),
                isAdmin(authentication), courseId, pageable);
    }

    /**
     * Marks one alert as read, as CA3 requires when the recipient opens the calibration console.
     *
     * @param principal authenticated caller.
     * @param authentication granted authorities of the caller.
     * @param alertId alert identifier.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     */
    @PatchMapping("/{alertId}/read")
    @Operation(summary = "Mark a governance alert as read")
    @RequirePermission(value = "notifications.ia-governance.acknowledge",
            legacyRoles = {"ADMIN", GovernanceRoles.DOCENTE_PERMISSION_ROLE})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@AuthenticationPrincipal final GatewayPrincipal principal,
                         final Authentication authentication,
                         @PathVariable final UUID alertId,
                         @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                 required = false) final UUID organizationId) {
        requireUser(principal);
        queryService.markRead(requireOrganizationId(organizationId), alertId, callerId(principal),
                isAdmin(authentication), Instant.now());
    }

    private static void requireUser(final GatewayPrincipal principal) {
        if (principal == null || !"user".equals(principal.type())) {
            throw new AccessDeniedException("Only end users may access governance alerts.");
        }
    }

    private static UUID requireOrganizationId(final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        return organizationId;
    }

    /**
     * Extracts the caller identifier from the gateway principal.
     *
     * @param principal authenticated caller.
     * @return the caller identifier.
     */
    private static UUID callerId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null) {
            throw ApiException.notAuthenticated();
        }
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException exception) {
            throw ApiException.missingUserIdentity(exception);
        }
    }

    /**
     * Tells whether the caller holds the ADMIN role, which grants global visibility.
     *
     * @param authentication granted authorities of the caller.
     * @return true when the caller is an admin.
     */
    private static boolean isAdmin(final Authentication authentication) {
        return authentication != null
                && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_AUTHORITY::equals);
    }
}

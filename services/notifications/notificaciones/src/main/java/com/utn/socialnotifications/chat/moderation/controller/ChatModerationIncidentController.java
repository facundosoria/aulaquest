package com.utn.socialnotifications.chat.moderation.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.moderation.dto.ChatModerationIncidentResponse;
import com.utn.socialnotifications.chat.moderation.model.ChatModerationIncident;
import com.utn.socialnotifications.chat.moderation.model.IncidentStatus;
import com.utn.socialnotifications.chat.moderation.model.ModerationSeverity;
import com.utn.socialnotifications.chat.moderation.service.ChatModerationIncidentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller exposing moderation incidents for docentes and platform administrators (HU 4/3 / T06).
 */
@RestController
@RequestMapping("${app.api.private-path}")
@Tag(name = "Chat Moderation Incidents", description = "Query moderation incidents for docentes and admins")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals", "checkstyle:MagicNumber"})
public class ChatModerationIncidentController {

    /** Authority of the platform administrator, the only role allowed to list a whole organization. */
    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    /** Default page size for incident queries. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Incident reads. */
    private final ChatModerationIncidentService incidentService;

    /**
     * Constructs the controller with required dependencies.
     *
     * @param service incident reads.
     */
    @Autowired
    public ChatModerationIncidentController(
            final ChatModerationIncidentService service) {
        this.incidentService = Objects.requireNonNull(service);
    }

    /**
     * Queries moderation incidents for a course with optional status/severity filtering and pagination.
     *
     * @param courseId course identifier.
     * @param status optional status filter.
     * @param severity optional severity filter.
     * @param pageable pagination parameters (default 20 items per page, sorted by createdAt DESC).
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @param principal authenticated caller.
     * @param authentication granted authorities of the caller.
     * @return page of moderation incident response DTOs of that organization (and course, when given).
     */
    @GetMapping({"/courses/{courseId}/moderation-incidents", "/moderation-incidents"})
    @RequirePermission(value = "notifications.moderation.read",
            legacyRoles = {"PROFESSOR", "DOCENTE", "ADMIN"})
    @Operation(summary = "Get course moderation incidents for docentes and admins")
    public Page<ChatModerationIncidentResponse> getModerationIncidents(
            @PathVariable(name = "courseId", required = false) final UUID courseId,
            @RequestParam(name = "status", required = false) final IncidentStatus status,
            @RequestParam(name = "severity", required = false) final ModerationSeverity severity,
            @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = "createdAt", direction = Sort.Direction.DESC) final Pageable pageable,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId,
            @AuthenticationPrincipal final GatewayPrincipal principal,
            final Authentication authentication) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }

        final Page<ChatModerationIncident> entities = incidentService.query(organizationId,
                callerId(principal), isAdmin(authentication), courseId, status, severity, pageable);

        return entities.map(ChatModerationIncidentResponse::fromEntity);
    }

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

    private static boolean isAdmin(final Authentication authentication) {
        return authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_AUTHORITY::equals);
    }
}

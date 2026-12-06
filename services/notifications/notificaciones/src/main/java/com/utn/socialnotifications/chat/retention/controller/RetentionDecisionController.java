package com.utn.socialnotifications.chat.retention.controller;

import com.utn.socialnotifications.chat.security.ReviewerSecurityResolver;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.retention.dto.RetentionDecisionResponse;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.service.RetentionDecisionService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for retention decision audit history consultation (HU 5/5 - T04, BR-01, BR-02).
 *
 * <p>Restricted exclusively to {@code ADMIN} role. Read-only records, never exposing message contents.</p>
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}/retention/decisions",
        "/api/chat/retention/decisions" })
@Tag(name = "Chat Retention Decision History",
        description = "Query endpoints for immutable retention decisions history (HU 5/5 - T04)")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionDecisionController {

    /** Default page size for decision queries. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Retention decision query service. */
    private final RetentionDecisionService decisionService;

    /** Reviewer security identity and role resolver. */
    private final ReviewerSecurityResolver securityResolver;

    /** Scopes retention decision history to the caller organization. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Constructs the controller with required dependencies.
     *
     * @param service retention decision service.
     * @param resolver reviewer security resolver.
     */
    public RetentionDecisionController(
            final RetentionDecisionService service,
            final ReviewerSecurityResolver resolver) {
        this(service, resolver, new OrganizationResourceGuard());
    }

    /**
     * Creates the controller with organization-aware audit queries.
     *
     * @param service retention decision service.
     * @param resolver reviewer security resolver.
     * @param resourceGuard organization resource guard.
     */
    @Autowired
    public RetentionDecisionController(
            final RetentionDecisionService service,
            final ReviewerSecurityResolver resolver,
            final OrganizationResourceGuard resourceGuard) {
        this.decisionService = Objects.requireNonNull(service, "service must not be null");
        this.securityResolver = Objects.requireNonNull(resolver, "resolver must not be null");
        this.organizationGuard = resourceGuard;
    }

    /**
     * Lists immutable retention decisions taken by administrators (HU 5/5 - T04, BR-01, BR-02).
     *
     * @param courseId optional course filter.
     * @param author optional author filter.
     * @param decidedBy optional alias for author filter.
     * @param action optional decision action filter.
     * @param fromDate optional lower bound timestamp.
     * @param toDate optional upper bound timestamp.
     * @param pageable pagination parameters.
     * @param userRolesHeader gateway user roles header.
     * @return paginated list of decision audit records.
     */
    @GetMapping
    @Operation(summary = "List retention decisions history",
            description = "Returns a paginated list of immutable retention decisions taken by administrators. "
                    + "Exclusive to ADMIN role (BR-01, BR-02).")
    @ApiResponse(responseCode = "200", description = "Retention decisions retrieved successfully")
    @ApiResponse(responseCode = "403", description = "Caller is not an administrator")
    public ResponseEntity<Page<RetentionDecisionResponse>> getDecisions(
            @Parameter(description = "Optional course filter")
            @RequestParam(name = "course_id", required = false) final UUID courseId,
            @Parameter(description = "Optional author administrator filter")
            @RequestParam(name = "author", required = false) final UUID author,
            @Parameter(description = "Optional alias for author filter")
            @RequestParam(name = "decided_by", required = false) final UUID decidedBy,
            @Parameter(description = "Optional action filter")
            @RequestParam(name = "action", required = false) final RetentionDecisionAction action,
            @Parameter(description = "Optional start date filter (ISO-8601)")
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) final Instant fromDate,
            @Parameter(description = "Optional end date filter (ISO-8601)")
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) final Instant toDate,
            @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = "decidedAt", direction = Sort.Direction.DESC)
            final Pageable pageable,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRolesHeader) {

        if (!securityResolver.isAdmin(userRolesHeader)) {
            throw new ChannelAccessDeniedException();
        }

        final UUID effectiveAuthor = (author != null) ? author : decidedBy;
        UUID organizationId = organizationGuard.currentOrganizationId();
        if (courseId != null) {
            organizationGuard.requireCourse(courseId);
        }
        final Page<RetentionDecisionResponse> page = decisionService.getDecisions(
                organizationId, courseId, effectiveAuthor, action, fromDate, toDate, pageable);
        return ResponseEntity.ok(page);
    }
}

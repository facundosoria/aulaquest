package com.utn.socialnotifications.chat.retention.controller;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import com.utn.socialnotifications.chat.security.ReviewerSecurityResolver;
import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.retention.dto.AnonymizationTrackingResponse;
import com.utn.socialnotifications.chat.retention.dto.AnonymizeRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.ExtendRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.RetentionBatchResponse;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.service.RetentionBatchService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for administrator retention decision tray (HU 5/5 - T01, T02, T03, RF-NFR-10).
 *
 * <p>Batch decisions require {@code notifications.retention.write} in permission mode and retain the
 * {@code ADMIN} role check in legacy authorization modes.</p>
 */
@RestController
@Validated
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}/retention/batches", "/api/chat/retention/batches" })
    @Tag(name = "Chat Retention Decision Tray",
            description = "Endpoints for administrator retention decision inbox (HU 5/5)")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class RetentionBatchController {

    /** Default page size for retention batch queries. */
    public static final int DEFAULT_PAGE_SIZE = 20;

    /** Retention batch query service. */
    private final RetentionBatchService retentionBatchService;

    /** Reviewer security identity and role resolver. */
    private final ReviewerSecurityResolver securityResolver;

    /** Scopes retention reads and mutations to the caller organization. */
    private final OrganizationResourceGuard organizationGuard;

    /** Permission mode used by the endpoint's business-level reviewer checks. */
    private final AuthzProperties authzProperties;

    /**
     * Constructs the controller with required dependencies.
     *
     * @param service retention batch service.
     * @param resolver reviewer security resolver.
     */
    public RetentionBatchController(
            final RetentionBatchService service,
            final ReviewerSecurityResolver resolver) {
        this(service, resolver, new OrganizationResourceGuard(), legacyAuthzProperties());
    }

    /**
     * Creates the controller with organization-aware retention checks and legacy authorization behavior.
     *
     * @param service retention batch service.
     * @param resolver reviewer security resolver.
     * @param resourceGuard organization resource guard.
     */
    public RetentionBatchController(
            final RetentionBatchService service,
            final ReviewerSecurityResolver resolver,
            final OrganizationResourceGuard resourceGuard) {
        this(service, resolver, resourceGuard, legacyAuthzProperties());
    }

    /**
     * Creates the controller with organization-aware retention checks.
     *
     * @param service retention batch service.
     * @param resolver reviewer security resolver.
     * @param resourceGuard organization resource guard.
     * @param authzConfig authorization mode.
     */
    @Autowired
    public RetentionBatchController(
            final RetentionBatchService service,
            final ReviewerSecurityResolver resolver,
            final OrganizationResourceGuard resourceGuard,
            final AuthzProperties authzConfig) {
        this.retentionBatchService = Objects.requireNonNull(service, "service must not be null");
        this.securityResolver = Objects.requireNonNull(resolver, "resolver must not be null");
        this.organizationGuard = resourceGuard;
        this.authzProperties = Objects.requireNonNull(authzConfig, "authzConfig must not be null");
    }

    /**
     * Lists retention batches awaiting or subject to administrator decision, ordered by expiration age (HU 5/5 - T01).
     *
     * @param courseId optional course filter.
     * @param state optional lifecycle state filter (defaults to {@link RetentionStatus#PENDIENTE_DE_DECISION}).
     * @param pageable pagination parameters.
     * @param userRolesHeader gateway user roles header.
     * @return paginated list of retention batches.
     */
    @GetMapping
    @Operation(summary = "List retention batches pending decision",
            description = "Returns a paginated list of retention batches ordered by expiration age (oldest first). "
                    + "Exclusive to ADMIN role (CA6).")
    @ApiResponse(responseCode = "200", description = "Retention batches retrieved successfully")
    @ApiResponse(responseCode = "403", description = "Caller is not an administrator (CA6)")
    public ResponseEntity<Page<RetentionBatchResponse>> getBatches(
            @Parameter(description = "Optional course filter")
            @RequestParam(name = "course_id", required = false) final UUID courseId,
            @Parameter(description = "Optional state filter (defaults to PENDIENTE_DE_DECISION)")
            @RequestParam(name = "state", required = false) final RetentionStatus state,
            @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = "retentionUntil", direction = Sort.Direction.ASC)
            final Pageable pageable,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRolesHeader) {

        if (!securityResolver.isAdmin(userRolesHeader)) {
            throw new ChannelAccessDeniedException();
        }

        final RetentionStatus effectiveState = (state != null) ? state : RetentionStatus.PENDIENTE_DE_DECISION;
        UUID organizationId = organizationGuard.currentOrganizationId();
        if (courseId != null) {
            organizationGuard.requireCourse(courseId);
        }
        final Page<RetentionBatchResponse> page =
                retentionBatchService.getBatches(organizationId, courseId, effectiveState, pageable);
        return ResponseEntity.ok(page);
    }

    /**
     * Extends the retention expiration of a batch pending decision with mandatory reason and audit (HU 5/5 - T02).
     *
     * @param batchId target retention batch identifier.
     * @param request extension payload containing new expiration date and reason.
     * @param userRolesHeader gateway user roles header.
     * @param userIdHeader gateway user identity header.
     * @param authHeader HTTP Authorization header.
     * @return updated batch metadata with VIGENTE state.
     */
    @PostMapping("/{batchId}/extend")
    @RequirePermission(value = "notifications.retention.write", legacyRoles = {"ADMIN"})
    @Operation(summary = "Extend retention batch expiration",
            description = "Extends the retention period of a batch in PENDIENTE_DE_DECISION state "
                    + "with a mandatory reason. "
                    + "Requires notifications.retention.write or the legacy ADMIN role (CA2, CA6).")
    @ApiResponse(responseCode = "200", description = "Batch extended successfully, transitioned back to VIGENTE")
    @ApiResponse(responseCode = "400", description = "Invalid request payload or past expiration date")
    @ApiResponse(responseCode = "403",
            description = "Caller lacks retention write permission or legacy ADMIN role (CA6)")
    @ApiResponse(responseCode = "404", description = "Retention batch not found")
    @ApiResponse(responseCode = "409", description = "Batch is not in PENDIENTE_DE_DECISION state (BR-01)")
    @ApiResponse(responseCode = "422", description = "Extension reason is missing or empty (BR-02)")
    public ResponseEntity<RetentionBatchResponse> extendBatch(
            @Parameter(description = "Target batch identifier")
            @PathVariable("batchId") final UUID batchId,
            @RequestBody(required = false) @Valid final ExtendRetentionBatchRequest request,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRolesHeader,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) final String userIdHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) final String authHeader) {

        if (!permissionModeEnabled() && !securityResolver.isAdmin(userRolesHeader)) {
            throw new ChannelAccessDeniedException();
        }

        final UUID adminUserId = securityResolver.resolveReviewerId(userIdHeader, authHeader);
        if (adminUserId == null) {
            throw new ChannelAccessDeniedException();
        }

        requireBatchOrganization(batchId);

        final RetentionBatchResponse response = retentionBatchService.extendBatch(batchId, adminUserId, request);
        return ResponseEntity.ok(response);
    }

    /**
     * Requests explicit batch anonymization with mandatory confirmation and reason (HU 5/5 - T03).
     *
     * @param batchId target retention batch identifier.
     * @param request anonymization payload containing explicit confirmation and reason.
     * @param userRolesHeader gateway user roles header.
     * @param userIdHeader gateway user identity header.
     * @param authHeader HTTP Authorization header.
     * @return tracking response with 202 Accepted.
     */
    @PostMapping("/{batchId}/anonymize")
    @RequirePermission(value = "notifications.retention.write", legacyRoles = {"ADMIN"})
    @Operation(summary = "Request batch anonymization with explicit confirmation",
            description = "Queues retention batch for asynchronous anonymization (HU 5/6). Requires explicit "
                    + "confirmation matching batchId and non-empty reason. Requires notifications.retention.write "
                    + "or the legacy ADMIN role (BR-01, BR-02, BR-03).")
    @ApiResponse(responseCode = "202", description = "Anonymization job queued successfully")
    @ApiResponse(responseCode = "403",
            description = "Caller lacks retention write permission or legacy ADMIN role (CA6)")
    @ApiResponse(responseCode = "404", description = "Retention batch not found")
    @ApiResponse(responseCode = "409", description = "Batch is not in PENDIENTE_DE_DECISION state (BR-03)")
    @ApiResponse(responseCode = "422", description = "Missing or invalid confirmation or missing reason (BR-01)")
    public ResponseEntity<AnonymizationTrackingResponse> anonymizeBatch(
            @Parameter(description = "Target batch identifier")
            @PathVariable("batchId") final UUID batchId,
            @RequestBody(required = false) @Valid final AnonymizeRetentionBatchRequest request,
            @RequestHeader(value = IdentityHeaders.USER_ROLES, required = false) final String userRolesHeader,
            @RequestHeader(value = IdentityHeaders.USER_ID, required = false) final String userIdHeader,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) final String authHeader) {

        if (!permissionModeEnabled() && !securityResolver.isAdmin(userRolesHeader)) {
            throw new ChannelAccessDeniedException();
        }

        final UUID adminUserId = securityResolver.resolveReviewerId(userIdHeader, authHeader);
        if (adminUserId == null) {
            throw new ChannelAccessDeniedException();
        }

        requireBatchOrganization(batchId);

        final AnonymizationTrackingResponse response =
                retentionBatchService.requestAnonymization(batchId, adminUserId, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    private void requireBatchOrganization(final UUID batchId) {
        UUID owner = retentionBatchService.organizationOf(batchId).orElseThrow(ResourceNotFoundException::new);
        organizationGuard.requireOrganization(owner);
    }

    private boolean permissionModeEnabled() {
        return authzProperties.getMode() == AuthzProperties.Mode.ON;
    }

    private static AuthzProperties legacyAuthzProperties() {
        final AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.OFF);
        return properties;
    }
}

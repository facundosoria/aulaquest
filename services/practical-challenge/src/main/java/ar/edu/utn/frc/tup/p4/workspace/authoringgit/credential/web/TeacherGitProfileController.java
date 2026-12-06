package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitPage;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileSummary;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitRevocationResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.ApiResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.PaginatedResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.PaginationResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitAccessModeRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitCredentialGroupRefResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitCredentialMetadataRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitCredentialResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitProfileSummaryResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitRevocationRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitRevocationResultResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Personal management of the caller's teacher Git credentials in the current
 * organization. These routes never create a credential or reveal a secret; they
 * only manage metadata, access reduction and revocation.
 */
@Tag(name = "Teacher Git profile", description = "Personal, organization-scoped teacher Git credentials")
@RestController
@RequestMapping("${app.api.private-path}/git-local/authorizations")
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class TeacherGitProfileController {

    /** Query members accepted by the credential list. */
    private static final Set<String> LIST_MEMBERS = Set.of("q", "status", "access_mode", "challenge_id",
            "group_id", "ungrouped", "sort", "page", "page_size");

    /** Default page size of the contract. */
    private static final int DEFAULT_PAGE_SIZE = 8;

    /** Legacy role that keeps the current grants. */
    private static final String LEGACY_ROLE = "PROFESSOR";

    /** Field path of the group selector. */
    private static final String GROUP_ID = "group_id";

    /** Accepted boolean literal. */
    private static final String TRUE_VALUE = "true";

    /** Accepted boolean literal. */
    private static final String FALSE_VALUE = "false";

    /** Selected bulk scope. */
    private static final String SCOPE_SELECTED = "SELECTED";

    /** Group bulk scope. */
    private static final String SCOPE_GROUP = "GROUP";

    /** All bulk scope. */
    private static final String SCOPE_ALL = "ALL";

    /** Read permission of the teacher Git authorizations. */
    private static final String READ_PERMISSION = "practical-challenge.git-authorization.read";

    /** Write permission of the teacher Git authorizations. */
    private static final String WRITE_PERMISSION = "practical-challenge.git-authorization.write";

    /** Profile use cases. */
    private final TeacherGitProfileService service;

    /**
     * Creates the controller.
     * @param profileService profile use cases
     */
    public TeacherGitProfileController(TeacherGitProfileService profileService) {
        this.service = profileService;
    }

    /**
     * Pages the caller's credentials.
     * @param params every query member
     * @param authentication the authenticated professor
     * @return the page envelope
     */
    @Operation(summary = "List the caller's teacher Git credentials")
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @GetMapping
    public ResponseEntity<PaginatedResponse<TeacherGitCredentialResponse>> list(
            @RequestParam Map<String, String> params,
            @Parameter(hidden = true) Authentication authentication) {
        requireOnly(params, LIST_MEMBERS);
        boolean ungrouped = booleanMember(params, "ungrouped");
        UUID groupId = uuidMember(params, GROUP_ID);
        if (ungrouped && groupId != null) {
            throw new TeacherGitProfileValidationException(GROUP_ID, "group_id and ungrouped are exclusive");
        }
        TeacherGitCredentialFilter filter = new TeacherGitCredentialFilter(params.get("q"), params.get("status"),
                params.get("access_mode"), uuidMember(params, "challenge_id"), groupId, ungrouped,
                params.get("sort"), intMember(params, "page", 0),
                intMember(params, "page_size", DEFAULT_PAGE_SIZE));
        TeacherGitPage<TeacherGitCredentialView> page = service.list(authentication.getName(), filter);
        return noStore(PaginatedResponse.of(page.items().stream()
                .map(TeacherGitProfileController::toResponse).toList(),
                new PaginationResponse(page.page(), page.pageSize(), page.totalItems(), page.totalPages()),
                Instant.now()));
    }

    /**
     * Returns the unfiltered summary of the caller.
     * @param authentication the authenticated professor
     * @return the summary envelope
     */
    @Operation(summary = "Summarize the caller's teacher Git credentials")
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<TeacherGitProfileSummaryResponse>> summary(
            @Parameter(hidden = true) Authentication authentication) {
        TeacherGitProfileSummary summary = service.summary(authentication.getName());
        return noStore(ApiResponse.of(new TeacherGitProfileSummaryResponse(summary.totalCount(),
                summary.activeCount(), summary.expiredCount(), summary.revokedCount(), summary.groupCount(),
                summary.pendingBootstrapCount()), Instant.now()));
    }

    /**
     * Returns one credential of the caller.
     * @param authorizationId the credential id
     * @param authentication the authenticated professor
     * @return the credential envelope
     */
    @Operation(summary = "Read one teacher Git credential")
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @GetMapping("/{authorizationId}")
    public ResponseEntity<ApiResponse<TeacherGitCredentialResponse>> get(@PathVariable UUID authorizationId,
            @Parameter(hidden = true) Authentication authentication) {
        return noStore(ApiResponse.of(toResponse(service.get(authentication.getName(), authorizationId)),
                Instant.now()));
    }

    /**
     * Changes the device label and/or the group. Expiration is immutable.
     * @param authorizationId the credential id
     * @param request the editable metadata
     * @param authentication the authenticated professor
     * @return the updated credential envelope
     */
    @Operation(summary = "Change the label or group of a credential")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @PatchMapping("/{authorizationId}")
    public ResponseEntity<ApiResponse<TeacherGitCredentialResponse>> patchMetadata(@PathVariable UUID authorizationId,
            @RequestBody TeacherGitCredentialMetadataRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        TeacherGitCredentialView view = service.updateMetadata(authentication.getName(), authorizationId,
                request.getDeviceLabel(), request.hasDeviceLabel(), request.getGroupId(), request.hasGroupId(),
                request.unknownMembers());
        return noStore(ApiResponse.of(toResponse(view), Instant.now()));
    }

    /**
     * Reduces the access of an active credential.
     * @param authorizationId the credential id
     * @param request the requested mode
     * @param authentication the authenticated professor
     * @return the updated credential envelope
     */
    @Operation(summary = "Reduce a credential to read-only")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @PatchMapping("/{authorizationId}/access-mode")
    public ResponseEntity<ApiResponse<TeacherGitCredentialResponse>> reduceAccess(@PathVariable UUID authorizationId,
            @RequestBody TeacherGitAccessModeRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        TeacherGitCredentialView view = service.reduceAccess(authentication.getName(), authorizationId,
                request.accessMode());
        return noStore(ApiResponse.of(toResponse(view), Instant.now()));
    }

    /**
     * Revokes one credential of the caller.
     * @param authorizationId the credential id
     * @param authentication the authenticated professor
     * @return an empty no-content response with no-store caching
     */
    @Operation(summary = "Revoke one teacher Git credential")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @DeleteMapping("/{authorizationId}")
    public ResponseEntity<Void> revoke(@PathVariable UUID authorizationId,
            @Parameter(hidden = true) Authentication authentication) {
        service.revoke(authentication.getName(), authorizationId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * Applies a bulk revocation selector.
     * @param request the selector
     * @param authentication the authenticated professor
     * @return the actual counts envelope
     */
    @Operation(summary = "Revoke credentials by selection, group or all")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @PostMapping("/revocations")
    public ResponseEntity<ApiResponse<TeacherGitRevocationResultResponse>> revokeBulk(
            @RequestBody TeacherGitRevocationRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        if (!request.unknownMembers().isEmpty()) {
            throw new TeacherGitProfileValidationException(request.unknownMembers().keySet().iterator().next(),
                    "this member is not allowed for the selected scope");
        }
        String scope = request.getScope() == null ? null : request.getScope().trim();
        boolean selected = SCOPE_SELECTED.equals(scope);
        boolean group = SCOPE_GROUP.equals(scope);
        boolean all = SCOPE_ALL.equals(scope);
        if (selected && request.hasGroupId()) {
            throw new TeacherGitProfileValidationException(GROUP_ID, "group_id is not allowed for SELECTED");
        }
        if (group && request.hasAuthorizationIds()) {
            throw new TeacherGitProfileValidationException("authorization_ids",
                    "authorization_ids are not allowed for GROUP");
        }
        if (all && (request.hasAuthorizationIds() || request.hasGroupId())) {
            throw new TeacherGitProfileValidationException("authorization_ids",
                    "ALL accepts neither authorization_ids nor group_id");
        }
        if (selected && request.getAuthorizationIds() != null
                && request.getAuthorizationIds().stream().anyMatch(Objects::isNull)) {
            throw new TeacherGitProfileValidationException("authorization_ids",
                    "authorization_ids must not contain null");
        }
        TeacherGitRevocationResult result = service.revokeBulk(authentication.getName(), scope,
                request.getAuthorizationIds(), request.getGroupId());
        return noStore(ApiResponse.of(new TeacherGitRevocationResultResponse(result.revokedCount(),
                result.cancelledBootstrapCount()), Instant.now()));
    }

    private static TeacherGitCredentialResponse toResponse(TeacherGitCredentialView view) {
        TeacherGitCredentialGroupRefResponse group = view.groupId() == null ? null
                : new TeacherGitCredentialGroupRefResponse(view.groupId(), view.groupName(), view.groupDeleted());
        return new TeacherGitCredentialResponse(view.authorizationId(), view.deviceLabel(), view.tokenPrefix(),
                view.challengeId(), view.challengeTitle(), view.challengeAccessible(), group,
                view.accessMode().name(), view.status().name(), view.createdAt(), view.lastUsedAt(),
                view.expiresAt(), view.revokedAt(), view.historyComplete());
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static void requireOnly(Map<String, String> params, Set<String> allowed) {
        for (String key : params.keySet()) {
            if (!allowed.contains(key)) {
                throw new TeacherGitProfileValidationException(key, "unknown query member");
            }
        }
    }

    private static UUID uuidMember(Map<String, String> params, String name) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException malformed) {
            throw new TeacherGitProfileValidationException(name, name + " must be a UUID", malformed);
        }
    }

    private static int intMember(Map<String, String> params, String name, int defaultValue) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException malformed) {
            throw new TeacherGitProfileValidationException(name, name + " must be an integer", malformed);
        }
    }

    private static boolean booleanMember(Map<String, String> params, String name) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return false;
        }
        if (TRUE_VALUE.equalsIgnoreCase(value)) {
            return true;
        }
        if (FALSE_VALUE.equalsIgnoreCase(value)) {
            return false;
        }
        throw new TeacherGitProfileValidationException(name, name + " must be true or false");
    }
}

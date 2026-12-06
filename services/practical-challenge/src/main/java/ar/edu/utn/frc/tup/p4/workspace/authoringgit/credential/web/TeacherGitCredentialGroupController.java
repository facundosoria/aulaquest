package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitGroupView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitPage;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitRevocationResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.ApiResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.PaginatedResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.PaginationResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitCredentialGroupRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitCredentialGroupResponse;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto.TeacherGitRevocationResultResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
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
import java.util.Set;
import java.util.UUID;

/**
 * Private credential groups of the caller in the current organization. Groups
 * can be created and renamed here, and deleted with an explicit destructive
 * action that revokes their credentials and cancels their pending bootstraps.
 */
@Tag(name = "Teacher Git profile", description = "Personal, organization-scoped teacher Git credentials")
@RestController
@RequestMapping("${app.api.private-path}/git-local/credential-groups")
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitCredentialGroupController {

    /** Query members accepted by the group list. */
    private static final Set<String> LIST_MEMBERS = Set.of("q", "page", "page_size");

    /** Default page size of the contract. */
    private static final int DEFAULT_PAGE_SIZE = 8;

    /** Legacy role that keeps the current grants. */
    private static final String LEGACY_ROLE = "PROFESSOR";

    /** Read permission of the teacher Git authorizations. */
    private static final String READ_PERMISSION = "practical-challenge.git-authorization.read";

    /** Write permission of the teacher Git authorizations. */
    private static final String WRITE_PERMISSION = "practical-challenge.git-authorization.write";

    /** Group use cases. */
    private final TeacherGitCredentialGroupService service;

    /**
     * Creates the controller.
     * @param groupService group use cases
     */
    public TeacherGitCredentialGroupController(TeacherGitCredentialGroupService groupService) {
        this.service = groupService;
    }

    /**
     * Pages the live groups of the caller.
     * @param params every query member
     * @param authentication the authenticated professor
     * @return the page envelope
     */
    @Operation(summary = "List the caller's credential groups")
    @RequirePerson
    @RequirePermission(value = READ_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @GetMapping
    public ResponseEntity<PaginatedResponse<TeacherGitCredentialGroupResponse>> list(
            @RequestParam Map<String, String> params,
            @Parameter(hidden = true) Authentication authentication) {
        requireOnly(params);
        int page = intMember(params, "page", 0);
        int pageSize = intMember(params, "page_size", DEFAULT_PAGE_SIZE);
        TeacherGitPage<TeacherGitGroupView> found = service.list(authentication.getName(), params.get("q"), page,
                pageSize);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(PaginatedResponse.of(found.items().stream()
                        .map(TeacherGitCredentialGroupController::toResponse).toList(),
                        new PaginationResponse(found.page(), found.pageSize(), found.totalItems(),
                                found.totalPages()), Instant.now()));
    }

    /**
     * Creates a live group for the caller.
     * @param request the requested name
     * @param authentication the authenticated professor
     * @return the created group envelope
     */
    @Operation(summary = "Create a credential group")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @PostMapping
    public ResponseEntity<ApiResponse<TeacherGitCredentialGroupResponse>> create(
            @RequestBody TeacherGitCredentialGroupRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        TeacherGitGroupView view = service.create(authentication.getName(), request.name());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(toResponse(view), Instant.now()));
    }

    /**
     * Renames a live group of the caller.
     * @param groupId the group id
     * @param request the requested name
     * @param authentication the authenticated professor
     * @return the renamed group envelope
     */
    @Operation(summary = "Rename a credential group")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @PatchMapping("/{groupId}")
    public ResponseEntity<ApiResponse<TeacherGitCredentialGroupResponse>> rename(@PathVariable UUID groupId,
            @RequestBody TeacherGitCredentialGroupRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        TeacherGitGroupView view = service.rename(authentication.getName(), groupId, request.name());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(toResponse(view), Instant.now()));
    }

    /**
     * Deletes a group, revoking its credentials and cancelling its pending bootstraps.
     * @param groupId the group id
     * @param authentication the authenticated professor
     * @return the actual counts envelope
     */
    @Operation(summary = "Delete a credential group")
    @RequirePerson
    @RequirePermission(value = WRITE_PERMISSION, legacyRoles = {LEGACY_ROLE})
    @DeleteMapping("/{groupId}")
    public ResponseEntity<ApiResponse<TeacherGitRevocationResultResponse>> delete(@PathVariable UUID groupId,
            @Parameter(hidden = true) Authentication authentication) {
        TeacherGitRevocationResult result = service.delete(authentication.getName(), groupId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(new TeacherGitRevocationResultResponse(result.revokedCount(),
                        result.cancelledBootstrapCount()), Instant.now()));
    }

    private static TeacherGitCredentialGroupResponse toResponse(TeacherGitGroupView view) {
        return new TeacherGitCredentialGroupResponse(view.groupId(), view.name(), view.createdAt(),
                view.updatedAt(), view.credentialCount(), view.activeCount(), view.expiredCount(),
                view.revokedCount(), view.pendingBootstrapCount());
    }

    private static void requireOnly(Map<String, String> params) {
        for (String key : params.keySet()) {
            if (!LIST_MEMBERS.contains(key)) {
                throw new TeacherGitProfileValidationException(key, "unknown query member");
            }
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
}

package ar.edu.utn.frc.tup.p4.community.forums.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.CreateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ForumResponse;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.ReorderForumsRequest;
import ar.edu.utn.frc.tup.p4.community.forums.dtos.UpdateForumRequest;
import ar.edu.utn.frc.tup.p4.community.forums.services.ForumService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Official cohort forums: members list them, teachers and admins manage them. */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Forums", description = "Endpoints de consulta y administracion de foros oficiales")
public class ForumController {

    /** Requires an authenticated caller. */
    private static final String AUTHENTICATED = "isAuthenticated()";

    /** Response code of a role that cannot perform the operation. */
    private static final String FORBIDDEN = "403";

    /** Response code of an unknown forum or an unprovisioned community. */
    private static final String NOT_FOUND = "404";

    /** Response code of a conflicting write, such as a read-only community. */
    private static final String CONFLICT = "409";

    /** Permission required by every forum write. */
    private static final String FORUM_WRITE = "community.forum.write";

    /** Authorized forum operations. */
    private final ForumService service;

    /**
     * Creates the controller.
     * @param forumService forum operations
     */
    public ForumController(final ForumService forumService) {
        this.service = forumService;
    }

    /**
     * Lists the forums of a cohort, archived ones included.
     * @param cohortId owning cohort
     * @param principal gateway identity
     * @return forums by display order, then title
     */
    @GetMapping("/cohorts/{cohortId}/forums")
    @RequirePermission(value = "community.cohort.read")
    @PreAuthorize(AUTHENTICATED)
    @Operation(summary = "List cohort forums by display order, then title",
            description = "Returns every forum of the cohort, archived ones included, without pagination:"
                    + " a cohort holds at most " + ForumService.MAX_FORUMS_PER_COHORT + " forums.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Forums of the cohort"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Not a member of the cohort"),
            @ApiResponse(responseCode = NOT_FOUND, description = "Community not provisioned")
    })
    public List<ForumResponse> list(@PathVariable final UUID cohortId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.list(cohortId, principal);
    }

    /**
     * Creates an official forum in a cohort.
     * @param cohortId owning cohort
     * @param request validated fields
     * @param principal gateway identity
     * @return the created forum
     */
    @PostMapping("/cohorts/{cohortId}/forums")
    @RequirePermission(value = FORUM_WRITE)
    @PreAuthorize(AUTHENTICATED)
    @Operation(summary = "Create a forum (teachers and admins)",
            description = "A cohort holds at most " + ForumService.MAX_FORUMS_PER_COHORT
                    + " forums, archived ones included;"
                    + " the description has at most " + CreateForumRequest.MAX_DESCRIPTION_LENGTH + " characters.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Forum created"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Role cannot create forums"),
            @ApiResponse(responseCode = NOT_FOUND, description = "Community not provisioned"),
            @ApiResponse(responseCode = CONFLICT, description = "Community is read-only, or the cohort already has"
                    + " the maximum number of forums (forum-limit-reached)"),
            @ApiResponse(responseCode = "422", description = "Invalid fields")
    })
    public ResponseEntity<ForumResponse> create(@PathVariable final UUID cohortId,
            @Valid @RequestBody final CreateForumRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(cohortId, request, principal));
    }

    /**
     * Reorders the forums of a cohort in one atomic write.
     * @param cohortId owning cohort
     * @param request every forum id of the cohort, in the new display order
     * @param principal gateway identity
     * @return all the forums of the cohort in the new order
     */
    @PutMapping("/cohorts/{cohortId}/forums/order")
    @RequirePermission(value = FORUM_WRITE)
    @PreAuthorize(AUTHENTICATED)
    @Operation(summary = "Reorder the forums of a cohort (teachers and admins)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Forums of the cohort in the new order"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Role cannot reorder forums"),
            @ApiResponse(responseCode = NOT_FOUND, description = "Community not provisioned"),
            @ApiResponse(responseCode = CONFLICT, description = "Community is read-only"),
            @ApiResponse(responseCode = "422",
                    description = "forum_ids is not exactly the set of forums of the cohort")
    })
    public List<ForumResponse> reorder(@PathVariable final UUID cohortId,
            @Valid @RequestBody final ReorderForumsRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.reorder(cohortId, request, principal);
    }

    /**
     * Partially updates a forum, including archiving and restoring it.
     * @param forumId forum to edit
     * @param request present fields replace the current ones
     * @param principal gateway identity
     * @return the updated forum
     */
    @PatchMapping("/forums/{forumId}")
    @RequirePermission(value = FORUM_WRITE)
    @PreAuthorize(AUTHENTICATED)
    @Operation(summary = "Edit, archive or restore a forum (teachers and admins)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Forum updated"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Role cannot edit forums"),
            @ApiResponse(responseCode = NOT_FOUND, description = "Forum not found"),
            @ApiResponse(responseCode = CONFLICT, description = "Community is read-only"),
            @ApiResponse(responseCode = "422", description = "Invalid fields")
    })
    public ForumResponse update(@PathVariable final UUID forumId,
            @Valid @RequestBody final UpdateForumRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.update(forumId, request, principal);
    }

    /**
     * Deletes a forum that has no posts; a forum with content can only be archived.
     * @param forumId forum to delete
     * @param principal gateway identity
     * @return 204 No Content
     */
    @DeleteMapping("/forums/{forumId}")
    @RequirePermission(value = FORUM_WRITE)
    @PreAuthorize(AUTHENTICATED)
    @Operation(summary = "Delete a forum without posts (teachers and admins)")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Forum deleted"),
            @ApiResponse(responseCode = FORBIDDEN, description = "Role cannot delete forums"),
            @ApiResponse(responseCode = NOT_FOUND, description = "Forum not found"),
            @ApiResponse(responseCode = CONFLICT,
                    description = "The forum has posts, or the community is read-only")
    })
    public ResponseEntity<Void> delete(@PathVariable final UUID forumId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        service.delete(forumId, principal);
        return ResponseEntity.noContent().build();
    }
}

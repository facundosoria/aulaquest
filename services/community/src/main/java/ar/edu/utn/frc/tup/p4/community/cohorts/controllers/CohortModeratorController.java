package ar.edu.utn.frc.tup.p4.community.cohorts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.AssignModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorAssignmentResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorListRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.ModeratorPageResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.RevokeModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.UpdateModeratorRequest;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortModeratorService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Student moderator management of a cohort: list, assign, update and revoke. */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/cohorts/{cohortId}/moderators")
@Tag(name = "Cohorts", description = "Gestion de alumnos moderadores de una cohorte")
// The four endpoints share the same security and OpenAPI annotation values.
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CohortModeratorController {

    /** Moderator management operations. */
    private final CohortModeratorService service;

    /**
     * Creates the controller.
     * @param moderatorService moderator management operations
     */
    public CohortModeratorController(final CohortModeratorService moderatorService) {
        this.service = moderatorService;
    }

    /**
     * Lists one page of the active and historical moderator assignments of the cohort.
     * @param cohortId cohort to list
     * @param request status, search, order and pagination
     * @param principal gateway identity
     * @return the page, its total and the students with a valid assignment
     */
    @GetMapping
    @RequirePermission(value = "community.moderator.read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List the moderator assignments of the cohort (active and historical)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "One page of the assignments of the cohort"),
            @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
            @ApiResponse(responseCode = "403", description = "Role without can_assign_moderators"),
            @ApiResponse(responseCode = "422", description = "Invalid query parameters"),
            @ApiResponse(responseCode = "503", description = "tpi-course unavailable")
    })
    public ModeratorPageResponse list(@PathVariable final UUID cohortId,
            @Valid @ParameterObject final ModeratorListRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.list(cohortId, request, principal);
    }

    /**
     * Designates a student of the cohort as moderator.
     * @param cohortId cohort of the assignment
     * @param request student, optional reason and expiration
     * @param principal gateway identity
     * @return the created assignment
     */
    @PostMapping
    @RequirePermission(value = "community.moderator.write")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Assign a student as cohort moderator")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Assignment created"),
            @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
            @ApiResponse(responseCode = "403", description = "Role without can_assign_moderators"),
            @ApiResponse(responseCode = "409", description = "Student already has a valid assignment"),
            @ApiResponse(responseCode = "422", description = "Invalid body or user is not a student of the cohort"),
            @ApiResponse(responseCode = "503", description = "tpi-course unavailable")
    })
    public ResponseEntity<ModeratorAssignmentResponse> assign(@PathVariable final UUID cohortId,
            @Valid @RequestBody final AssignModeratorRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.assign(cohortId, request, principal));
    }

    /**
     * Moves the expiration of the valid moderator assignment of a student.
     * @param cohortId cohort of the assignment
     * @param studentUserId student whose assignment is updated
     * @param request new expiration and optional reason
     * @param principal gateway identity
     * @return the updated assignment, with the history of its expiration
     */
    @PatchMapping("/{studentUserId}")
    @RequirePermission(value = "community.moderator.write")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Update the expiration of the valid moderator assignment of a student")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Assignment updated and the change audited"),
            @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
            @ApiResponse(responseCode = "403", description = "Role without can_assign_moderators"),
            @ApiResponse(responseCode = "404", description = "The student has no valid assignment"),
            @ApiResponse(responseCode = "422",
                    description = "Missing expires_at, not in the future, or past the longest designation")
    })
    public ModeratorAssignmentResponse update(@PathVariable final UUID cohortId,
            @PathVariable final UUID studentUserId,
            @Valid @RequestBody final UpdateModeratorRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.update(cohortId, studentUserId, request, principal);
    }

    /**
     * Revokes the valid moderator assignment of a student.
     * @param cohortId cohort of the assignment
     * @param studentUserId student whose assignment is revoked
     * @param request revocation reason
     * @param principal gateway identity
     * @return 204 No Content
     */
    @DeleteMapping("/{studentUserId}")
    @RequirePermission(value = "community.moderator.write")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Revoke the valid moderator assignment of a student")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Assignment revoked"),
            @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
            @ApiResponse(responseCode = "403", description = "Role without can_assign_moderators"),
            @ApiResponse(responseCode = "404", description = "The student has no valid assignment"),
            @ApiResponse(responseCode = "422", description = "Missing or invalid revocation_reason")
    })
    public ResponseEntity<Void> revoke(@PathVariable final UUID cohortId,
            @PathVariable final UUID studentUserId,
            @Valid @RequestBody final RevokeModeratorRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        service.revoke(cohortId, studentUserId, request, principal);
        return ResponseEntity.noContent().build();
    }
}

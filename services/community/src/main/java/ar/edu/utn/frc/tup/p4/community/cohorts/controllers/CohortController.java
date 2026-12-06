package ar.edu.utn.frc.tup.p4.community.cohorts.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortCommunityResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.dtos.CohortMeResponse;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cohort community entry points: the community itself and the caller view. */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Cohorts", description = "Acceso a la comunidad de una cohorte")
public class CohortController {

    /** Community entry-point operations. */
    private final CohortCommunityService service;

    /**
     * Creates the controller.
     * @param cohortCommunityService community entry points
     */
    public CohortController(final CohortCommunityService cohortCommunityService) {
        this.service = cohortCommunityService;
    }

    /**
     * Returns the cohort community, provisioning it on first visit.
     * @param cohortId cohort to look up
     * @param principal gateway identity
     * @return the provisioned community
     */
    @GetMapping("/cohorts/{cohortId}")
    @RequirePermission(value = "community.cohort.read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get the cohort community (members only, auto-provisioned)")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Community of the cohort"),
            @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
            @ApiResponse(responseCode = "403", description = "Not a member of the cohort"),
            @ApiResponse(responseCode = "404", description = "Cohort unknown to tpi-course"),
            @ApiResponse(responseCode = "503", description = "tpi-course unavailable")
    })
    public CohortCommunityResponse getCommunity(@PathVariable final UUID cohortId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.getCommunity(cohortId, principal);
    }

    /**
     * Returns the caller view: wire role, moderation flags and D8 matrix.
     * @param cohortId cohort to look up
     * @param principal gateway identity
     * @return the effective role view
     */
    @GetMapping("/cohorts/{cohortId}/me")
    @RequirePermission(value = "community.cohort.read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get my effective role and permission matrix in the cohort")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Role and permissions of the caller"),
            @ApiResponse(responseCode = "401", description = "Missing gateway identity"),
            @ApiResponse(responseCode = "403", description = "Not a member of the cohort"),
            @ApiResponse(responseCode = "404", description = "Cohort unknown to tpi-course"),
            @ApiResponse(responseCode = "503", description = "tpi-course unavailable")
    })
    public CohortMeResponse getMe(@PathVariable final UUID cohortId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return service.getMe(cohortId, principal);
    }
}

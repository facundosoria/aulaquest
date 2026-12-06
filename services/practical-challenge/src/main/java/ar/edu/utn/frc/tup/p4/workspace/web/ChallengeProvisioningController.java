package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeProvisioningStatusResponse;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Provisioning state of the template repository of a challenge: the status the
 * professor editor polls while the repository is created in the background, and
 * the retry of a provisioning that failed.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChallengeProvisioningController {

    /** Authority granted to a caller that is another microservice. */
    private static final String MS_AUTHORITY = "ROLE_MS";

    /** HTTP status code of a successful read, documented on the status endpoint. */
    private static final String CODE_OK = "200";

    /** HTTP status code of a missing challenge, documented on both endpoints. */
    private static final String CODE_NOT_FOUND = "404";

    /** Provisioning use cases. */
    private final ChallengeProvisioningService service;

    /**
     * Reads where the template repository of a challenge stands.
     * @param id the challenge id
     * @param authentication the caller, the creator professor or another microservice
     * @return the provisioning status
     */
    @Operation(
            summary = "Read the provisioning status of a challenge",
            description = "Returns whether the template repository of the challenge is being created "
                    + "(PROVISIONING), exists (READY) or could not be created (FAILED), with a retryable "
                    + "hint and the snapshot comparison. baseline_matches is null until READY. "
                    + "Requires the PROFESSOR role (creator) or the MS role")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = CODE_OK,
                    description = "The provisioning status of the challenge",
                    content = @Content(schema = @Schema(implementation = ChallengeProvisioningStatusResponse.class))),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = "The challenge does not exist or is hidden from the caller",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePermission(value = "practical-challenge.challenge-authoring.read", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"},
            serviceScopes = {"practical-challenge.ping.read"})
    @GetMapping("/{id}/provisioning-status")
    public ChallengeProvisioningStatusResponse status(@PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        boolean serviceCaller = authentication.getAuthorities().stream()
                .anyMatch(authority -> MS_AUTHORITY.equals(authority.getAuthority()));
        return service.status(id, authentication.getName(), serviceCaller);
    }

    /**
     * Queues a failed provisioning again.
     * @param id the challenge id
     * @param authentication the creator professor
     * @return the status right after queueing it
     */
    @Operation(
            summary = "Retry the provisioning of a challenge",
            description = "Queues a FAILED provisioning again with a fresh attempt budget; the repository a "
                    + "failed run left behind is reused. Rate limited per challenge (429 with Retry-After). "
                    + "Requires the PROFESSOR role (creator)")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "The provisioning was queued again",
                    content = @Content(schema = @Schema(implementation = ChallengeProvisioningStatusResponse.class))),
            @ApiResponse(
                    responseCode = CODE_NOT_FOUND,
                    description = "The challenge does not exist or is hidden from the caller",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "The provisioning has not failed (problem type challenge-not-failed)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "429",
                    description = "Too many retries were requested for the challenge",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.challenge.write", legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PostMapping("/{id}/provisioning/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ChallengeProvisioningStatusResponse retry(@PathVariable String id,
            @Parameter(hidden = true) Authentication authentication) {
        return service.retry(id, authentication.getName());
    }
}

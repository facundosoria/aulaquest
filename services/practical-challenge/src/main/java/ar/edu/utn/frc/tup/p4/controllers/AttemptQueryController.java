package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.dtos.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.AttemptService;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Attempt query controller.
 *
 * <p>The caller id comes from the gateway identity. Reading the detail of an
 * attempt is restricted to the student who owns it, an assigned teacher of its
 * course, or another microservice, and it also decides who sees the reference
 * to the challenge content repository.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
public class AttemptQueryController {

    /**
     * HTTP status code of a successful read, repeated across this
     * controller's {@code @ApiResponse} annotations.
     */
    private static final String OK_CODE = "200";

    /**
     * Description of a successful read, repeated across this controller's
     * {@code @ApiResponse} annotations.
     */
    private static final String OK_DESCRIPTION = "Successful operation";

    /**
     * HTTP status code of an unexpected failure, repeated across this
     * controller's {@code @ApiResponse} annotations.
     */
    private static final String SERVER_ERROR_CODE = "500";

    /**
     * Description of an unexpected failure, repeated across this
     * controller's {@code @ApiResponse} annotations.
     */
    private static final String SERVER_ERROR_DESCRIPTION = "Internal Server Error";

    /**
     * Attempt service.
     */
    private final AttemptService service;

    /**
     * Lists the attempts.
     * @param authentication the caller; a student-only caller lists only their own
     * @return the attempts, from the most recent to the oldest
     */
    @Operation(
            summary = "List the attempts",
            description = "Returns the summary of attempts visible to the caller. A student-only caller lists "
                    + "their own attempts; with multi-org enabled, people are restricted to their organization "
                    + "and professors are further restricted to cohorts they teach. Service callers retain "
                    + "their existing service authorization.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = OK_DESCRIPTION),
            @ApiResponse(
                    responseCode = SERVER_ERROR_CODE,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePermission(value = "practical-challenge.attempt.read", legacyRoles = {"STUDENT", "PROFESSOR"})
    @GetMapping
    public List<AttemptResponse> findAll(@Parameter(hidden = true) Authentication authentication) {
        return service.findAll(authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication));
    }

    /**
     * Finds the detail of an attempt by id.
     * @param id the attempt id
     * @param authentication the caller; a student can only read their own attempt
     *        and a professor only an attempt of a course they teach
     * @return the attempt found
     */
    @Operation(
            summary = "Find an attempt by id",
            description = "Returns the full detail of an attempt. Requires the PROFESSOR, STUDENT or MS role; "
                    + "a student can only read their own attempt (another one answers 403 access-denied, while "
                    + "an unknown attempt answers 404), a professor only an attempt of a course they teach "
                    + "(another one answers 403 access-denied), and a service caller can read any. "
                    + "Only the challenge creator receives the content repository references")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = OK_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = AttemptDetailResponse.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "The attempt is not the student's, or the professor is not an assigned teacher "
                            + "of the attempt's course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "No attempt exists with that id (attempt-not-found)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "503",
                    description = "Teaching membership cannot be confirmed",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = SERVER_ERROR_CODE,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePermission(value = "practical-challenge.attempt.read",
            legacyRoles = {"STUDENT", "PROFESSOR", "MS"})
    @GetMapping("/{id}")
    public AttemptDetailResponse findById(@PathVariable String id,
                                          @Parameter(hidden = true) Authentication authentication) {
        return service.findById(id, authentication.getName(), CallerRoles.isStudentOnly(authentication),
                CallerRoles.isMs(authentication));
    }

    /**
     * Backup existence check for Motor: whether an attempt has been
     * finalized (submitted). It exists for when the {@code AttemptFinalized}
     * event is lost, so only another microservice may call it.
     * @param id the attempt id
     * @return the attempt id, whether it is finalized and its submission instant
     */
    @Operation(
            summary = "Check whether an attempt is finalized",
            description = "Backup read for the AttemptFinalized event. Requires the MS role")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = OK_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = AttemptFinalizedResponse.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "The attempt does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = SERVER_ERROR_CODE,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasRole('MS')")
    @GetMapping("/{id}/finalized")
    public AttemptFinalizedResponse finalized(@PathVariable String id) {
        return service.finalized(id);
    }

    /**
     * Backup existence/idempotency check for Motor: confirms an attempt was
     * provisioned and returns the references needed to detect drift between
     * what Motor requested when opening it and what this service actually
     * resolved. Only another microservice may call it.
     * @param id the attempt id
     * @return the provisioning status of the attempt
     */
    @Operation(
            summary = "Check the provisioning status of an attempt",
            description = "Backup existence/idempotency read for opening an attempt. Requires the MS role")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = OK_CODE,
                    description = OK_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = AttemptProvisioningStatusResponse.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "The attempt does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = SERVER_ERROR_CODE,
                    description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasRole('MS')")
    @GetMapping("/{id}/provisioning-status")
    public AttemptProvisioningStatusResponse provisioningStatus(@PathVariable String id) {
        return service.provisioningStatus(id);
    }
}

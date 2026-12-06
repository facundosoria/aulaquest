package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.CallerRoles;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.EvaluationService;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Evaluation engine endpoint: scores the snapshot of a solution the front
 * holds. The secret tests are resolved server side and never returned.
 */
@RestController
@RequestMapping("${app.api.private-path}/engine")
@RequiredArgsConstructor
public class EngineController {

    /**
     * Evaluation service.
     */
    private final EvaluationService service;

    /**
     * Evaluates one solution.
     * @param request the solution snapshot and what to evaluate it against
     * @param authentication the caller: a student-only caller evaluates own
     *        attempts, a professor attempts of a course they teach
     * @return the evaluation: with the sandbox answering it is COMPLETED or
     *         NO_COMPILE, and PARTIAL_PENDING while the dynamic dimensions are unknown
     */
    @Operation(
            summary = "Evaluate a solution",
            description = "Runs the static analysis and the secret tests over the given snapshot and returns "
                    + "the weighted quality, the suggested verdict and the feedback. Requires the PROFESSOR "
                    + "or STUDENT role; a student evaluates only their own attempts (another one answers 404) "
                    + "and a professor only an attempt of a course they teach (another one answers "
                    + "403 access-denied). Uses the attempt's immutable rubric version; profile_id is ignored. "
                    + "Legacy attempts are pinned once using their stored correction, challenge profile or default.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Evaluation produced",
                    content = @Content(schema = @Schema(implementation = EvaluationResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid data",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "The professor is not an assigned teacher of the attempt's course (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "The attempt, the challenge tests or the profile do not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "With the asynchronous sandbox, the attempt has no frozen submission to grade "
                            + "(repository-conflict): the student has to deliver first",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "413",
                    description = "With the asynchronous sandbox, the delivered commit exceeds the review limits "
                            + "(submission-too-large)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "502",
                    description = "The Git provider rejected the read of the delivered commit (provider-rejected)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "503",
                    description = "The Git provider failed or the course has no Git workspace configured "
                            + "(provider-unavailable, workspace-not-configured); the call can be repeated",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt-evaluation.write",
            legacyRoles = {"PROFESSOR", "STUDENT"})
    @PostMapping("/evaluate")
    public EvaluationResponse evaluate(
            @Valid @RequestBody EvaluationRequest request,
            @Parameter(hidden = true) Authentication authentication) {
        return service.evaluate(request, authentication.getName(), CallerRoles.isStudentOnly(authentication));
    }
}

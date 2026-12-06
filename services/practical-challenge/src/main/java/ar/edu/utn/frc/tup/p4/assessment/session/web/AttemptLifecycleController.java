package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptActivationService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptActivationService.ActivationRefused;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService.AlreadyActivated;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService.InvalidAbort;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Service-only lifecycle commands of a practical attempt: the authoritative
 * activation and the terminal technical abort. They are called by the Motor with
 * the existing {@code MS} role, the {@code practical-challenge.ping.read} service
 * scope and an organization-bound service token.
 */
@Tag(name = "Attempt lifecycle", description = "Authoritative activation and technical abort of an attempt")
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptLifecycleController {

    /** Activation use case. */
    private final AttemptActivationService activations;

    /** Technical abort use case. */
    private final AttemptTechnicalAbortService aborts;

    /**
     * Applies the authoritative activation computed by the Motor.
     * @param attemptId the attempt
     * @param request the activation
     * @return the applied activation, or the first one on an idempotent replay
     */
    @Operation(summary = "Activate a READY attempt with a currently connected desktop",
            description = "Idempotent on activation_key. Re-checks READY, the connected session and the absolute "
                    + "deadline under the attempt row lock; never moves an applied start/deadline.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Activation applied or replayed",
                    content = @Content(schema = @Schema(implementation = AttemptActivationResponse.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found or foreign organization",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "Pending, conflict or terminal refusal",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "Invalid activation body",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasRole('MS')")
    @RequirePermission(value = "practical-challenge.attempt.write",
            serviceScopes = {"practical-challenge.ping.read"})
    @PostMapping("/activation")
    public AttemptActivationResponse activate(@PathVariable String attemptId,
            @RequestBody AttemptActivationRequest request) {
        return activations.activate(attemptId, request);
    }

    /**
     * Aborts an attempt technically, exactly once.
     * @param attemptId the attempt
     * @param request the abort
     * @return the terminal state with its durable cleanup acknowledgement
     */
    @Operation(summary = "Technically abort a not-yet-active attempt",
            description = "Durable and idempotent on abort_key. Fences late READY, revokes the session and live "
                    + "code, enqueues the safe repository cleanup and never touches academic resources. If the "
                    + "attempt already activated it answers 409 ALREADY_ACTIVATED so the Motor reconciles. An "
                    + "identity that has no row yet is fenced first and answered with cleanup NOT_REQUIRED when "
                    + "the caller is an authenticated service organization; without that scope it stays 404.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Abort applied or replayed",
                    content = @Content(schema = @Schema(implementation = AttemptAbortResponse.class))),
            @ApiResponse(responseCode = "404", description = "Attempt not found, foreign organization, or no "
                    + "authenticated service organization to fence", content = @Content(schema = @Schema(
                            implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "Attempt already activated",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "400", description = "Invalid abort body",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasRole('MS')")
    @RequirePermission(value = "practical-challenge.attempt.write",
            serviceScopes = {"practical-challenge.ping.read"})
    @PostMapping("/abort")
    public AttemptAbortResponse abort(@PathVariable String attemptId, @RequestBody AttemptAbortRequest request) {
        return aborts.abort(attemptId, request);
    }

    /**
     * Answers an activation refusal with the frozen problem shape.
     * @param refusal the refusal
     * @return the problem response
     */
    @ExceptionHandler(ActivationRefused.class)
    public ResponseEntity<ErrorApi> activationRefused(ActivationRefused refusal) {
        return problem(refusal.getStatus(), refusal.getCode(), refusal.getMessage(), refusal.getExtensions());
    }

    /**
     * Answers an abort of an already active attempt, carrying the active pair for reconciliation.
     * @param alreadyActive the refusal
     * @return the problem response
     */
    @ExceptionHandler(AlreadyActivated.class)
    public ResponseEntity<ErrorApi> alreadyActivated(AlreadyActivated alreadyActive) {
        Map<String, Object> extensions = new LinkedHashMap<>();
        extensions.put("retryable", false);
        extensions.put("activation_key", alreadyActive.getAttempt().getActivationKey());
        extensions.put("activated_at", alreadyActive.getAttempt().getActivatedAt());
        extensions.put("started_at", alreadyActive.getAttempt().getActivationStartedAt());
        extensions.put("deadline", alreadyActive.getAttempt().getActivationDeadline());
        return problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_ALREADY_ACTIVATED,
                alreadyActive.getMessage(), extensions);
    }

    /**
     * Answers an invalid abort body.
     * @param invalid the refusal
     * @return the problem response
     */
    @ExceptionHandler(InvalidAbort.class)
    public ResponseEntity<ErrorApi> invalidAbort(InvalidAbort invalid) {
        return problem(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR, invalid.getMessage(),
                Map.of("retryable", false));
    }

    /**
     * Answers an unknown attempt.
     * @param missing the refusal
     * @return the problem response
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    public ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException missing) {
        return problem(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, missing.getMessage(),
                Map.of("retryable", false));
    }

    private static ResponseEntity<ErrorApi> problem(HttpStatus status, PracticalErrorCode code, String detail,
            Map<String, Object> extensions) {
        return ProblemResponses.coded(status, code, code.legacySlug(), detail, extensions);
    }
}

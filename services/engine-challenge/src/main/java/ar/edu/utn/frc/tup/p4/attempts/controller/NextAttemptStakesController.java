package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.NextAttemptStakesQuery;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.NextAttemptStakesRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.NextAttemptStakesResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Service-only prediction of the life stake of a student's next attempt (issue #536). */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/students/{studentId}/next-attempt-stakes")
public class NextAttemptStakesController {
    /** Next attempt stake query. */
    private final NextAttemptStakesQuery stakes;

    /** Creates the HTTP adapter.
     * @param query next attempt stake query
     */
    public NextAttemptStakesController(NextAttemptStakesQuery query) {
        stakes = query;
    }

    /** Predicts, without side effects, whether the next NORMAL attempt of each challenge risks a life.
     * @param courseId course cohort
     * @param studentId student
     * @param request challenges and node retry overrides
     * @param authentication Gateway identity holding the owning organization
     * @return one result per requested challenge
     */
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = "engine-challenge.attempt.read",
            serviceScopes = {"engine-challenge.attempt.stakes.read"})
    @PreAuthorize("T(ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal).service(authentication) "
            + "and hasAuthority('engine-challenge.attempt.stakes.read')")
    @Operation(operationId = "getNextAttemptStakes", summary = "Predict the life stake of the next attempt",
            description = "Service-only, read-only, limited to 100 challenges. Answers what opening the next "
                    + "NORMAL attempt would decide: attempt_number counts the attempts that consume the retry "
                    + "budget, effective_retries applies allowed_retries (null leaves the version in charge) "
                    + "capped by the cohort PAR-13 ceiling, or keeps the allowance frozen by the series, and "
                    + "life_at_stake is attempt_number >= 1 + effective_retries unless the student already "
                    + "approved the challenge. An active attempt is resumed, not opened: life_at_stake is "
                    + "false and attempt_number and effective_retries are the attempt's frozen values. "
                    + "An unknown, foreign or unpublished challenge, or a legacy series without a frozen "
                    + "allowance, answers null values.",
            tags = {"attempt-controller"})
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Next attempt stakes returned"),
            @ApiResponse(responseCode = "400", description = "Invalid batch", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403", description = "Service scope required", content = @Content),
            @ApiResponse(responseCode = "503", description = "Courses parameters unavailable",
                    content = @Content)
    })
    public NextAttemptStakesResponse lookup(@PathVariable UUID courseId, @PathVariable UUID studentId,
            @Valid @RequestBody NextAttemptStakesRequest request, Authentication authentication) {
        return stakes.lookup(CurrentUser.organizationOf(authentication), courseId, studentId,
                request.challenges());
    }
}

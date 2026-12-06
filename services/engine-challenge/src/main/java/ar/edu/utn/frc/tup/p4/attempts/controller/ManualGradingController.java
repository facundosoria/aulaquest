package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.ManualGradingService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ManualGradeRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP adapter for professor manual grading (G09-HU40). */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challengeId}/intentos")
public class ManualGradingController {

    /** Manual grading use case. */
    private final ManualGradingService gradingService;

    /** Creates the manual grading HTTP adapter.
     * @param manualGradingService manual grading use case
     */
    public ManualGradingController(ManualGradingService manualGradingService) {
        gradingService = manualGradingService;
    }

    /** Records a professor-assigned grade and closes the attempt.
     * @param challengeId challenge from the request URL
     * @param attemptId attempt to grade
     * @param request validated grade request containing the score
     * @param authentication Gateway-provided identity
     * @return 200 on successful grading
     */
    @PostMapping("/{intentoId}/calificacion")
    @RequirePermission(value = "engine-challenge.attempt.grade", legacyRoles = {"PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "recordManualGrade",
            summary = "Record a manual grade for an attempt",
            description = "Applies a professor-entered grade to a SUBMITTED (pure MANUAL) or "
                    + "PENDING_MANUAL (MIXED) attempt and closes it with the calculated verdict. "
                    + "Practical challenges only: theoretical attempts answer 409 because Teoricos "
                    + "owns their manual grading.",
            tags = {"attempt-controller"})
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Grade recorded and attempt closed"),
            @ApiResponse(responseCode = "400", description = "Invalid grade request", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Caller is not an admin and lacks an editing assignment in the attempt's course",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt does not exist", content = @Content),
            @ApiResponse(responseCode = "409",
                    description = "Attempt is not awaiting a manual grade, is configured for automatic grading, "
                            + "or belongs to a theoretical challenge graded by Teoricos",
                    content = @Content)
    })
    public ResponseEntity<Void> recordManualGrade(
            @PathVariable UUID challengeId,
            @PathVariable("intentoId") UUID attemptId,
            @Valid @RequestBody ManualGradeRequest request,
            Authentication authentication) {
        CurrentUser current = CurrentUser.from(authentication);
        gradingService.grade(challengeId, attemptId, request.score(), current.id(), current.admin(),
                current.organizationId());
        return ResponseEntity.ok().build();
    }
}

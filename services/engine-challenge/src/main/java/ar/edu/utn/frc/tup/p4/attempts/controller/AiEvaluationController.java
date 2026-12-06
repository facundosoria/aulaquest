package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiEvaluationService;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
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

/**
 * HTTP adapter for the deferred Tema 07 AI usage evaluation forwarded by Tema 05.
 *
 * <p>Reachable only through the Gateway with the practical-challenge-service identity and its
 * dedicated scope. Reception is durable and idempotent on the original Tema 07 event identity;
 * success means the fact was persisted, never that rewards were already applied.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts/{attemptId}/ai-evaluation")
@SuppressWarnings("PMD.CommentSize")
public class AiEvaluationController {

    /** Service caller identity propagated by the Gateway. */
    public static final String PRACTICAL_SERVICE = "practical-challenge-service";

    /** Scope granting AI evaluation forwarding. */
    private static final String AI_EVALUATION_SCOPE = "practical-challenge.ai-evaluation.write";

    /** Deferred AI evaluation use case. */
    private final AttemptAiEvaluationService evaluations;

    /**
     * Creates the AI evaluation HTTP adapter.
     *
     * @param evaluationService deferred AI evaluation use case
     */
    public AiEvaluationController(AttemptAiEvaluationService evaluationService) {
        evaluations = evaluationService;
    }

    /**
     * Receives one AI evaluation fact for an attempt.
     *
     * @param attemptId Motor attempt identity
     * @param request forwarded evaluation
     * @param authentication Gateway identity holding the attempt organization
     * @return empty success once the fact is persisted
     */
    @PostMapping
    @RequirePermission(value = "engine-challenge.attempt.write",
            serviceScopes = {AI_EVALUATION_SCOPE})
    @PreAuthorize("hasRole('MS') and authentication.name == '" + PRACTICAL_SERVICE
            + "' and hasAuthority('" + AI_EVALUATION_SCOPE + "')")
    @Operation(operationId = "receiveAiEvaluation",
            summary = "Receive a deferred AI usage evaluation",
            description = "Persists the Tema 07 result forwarded by Tema 05 and applies it to the "
                    + "pending reward calculation when the technical correction is already stored. "
                    + "Idempotent by source_event_id; authenticated through the Gateway with the "
                    + "practical-challenge-service identity.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Fact stored, duplicate, or late-registered"),
            @ApiResponse(responseCode = "400", description = "Invalid evaluation body", content = @Content),
            @ApiResponse(responseCode = "401", description = "Missing or invalid identity", content = @Content),
            @ApiResponse(responseCode = "403",
                    description = "Wrong service identity or missing scope", content = @Content),
            @ApiResponse(responseCode = "404", description = "Attempt does not exist", content = @Content),
            @ApiResponse(responseCode = "409",
                    description = "Evaluation conflicts with the attempt state or a stored fact",
                    content = @Content)
    })
    public ResponseEntity<Void> receive(
            @PathVariable UUID attemptId,
            @Valid @RequestBody AiEvaluationRequest request,
            Authentication authentication) {
        evaluations.receive(attemptId, request, CurrentUser.organizationOf(authentication));
        return ResponseEntity.ok().build();
    }
}

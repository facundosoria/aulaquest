package ar.edu.utn.frc.tup.p4.attempts.controller;

import ar.edu.utn.frc.tup.p4.attempts.service.AttemptEconomicBreakdownQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFeedbackQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptLifeOutcomeReconciler;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptEconomicBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptFeedbackSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLifeOutcomeResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptLifeOutcomeStatus;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReviewResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Summary and review of an attempt composed by the engine, by attempt id alone (#316).
 *
 * <p>Both answer the academic result the engine owns and the technical feedback of the
 * correction that set it. They are reads: they never open an attempt nor create a workspace.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path}/attempts/{attemptId}")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class AttemptFeedbackController {
    /** Role a student caller carries. */
    private static final String STUDENT_ROLE = "ROLE_STUDENT";
    /** Role a professor caller carries. */
    private static final String PROFESSOR_ROLE = "ROLE_PROFESSOR";

    /** Feedback composition use case. */
    private final AttemptFeedbackQuery feedback;
    /** Authoritative life outcome query use case. */
    private final AttemptLifeOutcomeQuery lifeOutcomes;
    /** Reconciles a pending life outcome with Accounting snapshots when enabled. */
    private final AttemptLifeOutcomeReconciler lifeReconciler;
    /** Authoritative economic breakdown query use case. */
    private final AttemptEconomicBreakdownQuery economicBreakdowns;

    /**
     * Summarizes an attempt for Roadmap.
     *
     * @param attemptId attempt to summarize
     * @param language language the feedback should come in
     * @param authentication identity propagated by the Gateway
     * @return the academic result and up to three findings
     */
    @GetMapping("/summary")
    @RequirePermission(value = "engine-challenge.attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getAttemptFeedbackSummary",
            summary = "Resumen del intento: resultado y hasta tres hallazgos",
            description = "Devuelve el resultado academico del Motor y hasta tres hallazgos de la correccion que "
                    + "fijo ese resultado, en el idioma de Accept-Language. feedback_state explica cuando no hay "
                    + "hallazgos; si Practicos no responde, el resultado se devuelve igual con "
                    + "TEMPORARILY_UNAVAILABLE. Nunca abre un intento.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Resumen compuesto",
                    content = @Content(schema = @Schema(implementation = AttemptFeedbackSummaryResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Intento de otro alumno o curso no asignado",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "El intento no existe", content = @Content)
    })
    public ResponseEntity<AttemptFeedbackSummaryResponse> getSummary(
            @Parameter(description = "Intento a resumir") @PathVariable UUID attemptId,
            @Parameter(description = "Idioma del feedback (es o en)")
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language,
            Authentication authentication) {
        CurrentUser caller = CurrentUser.from(authentication);
        return ResponseEntity.ok(feedback.summary(attemptId, caller.id(), caller.organizationId(),
                hasRole(authentication, STUDENT_ROLE), requiresCourseAccess(authentication, caller), language));
    }

    /**
     * Reviews an attempt in detail.
     *
     * @param attemptId attempt to review
     * @param language language the feedback should come in
     * @param authentication identity propagated by the Gateway
     * @return the academic result and the technical detail of its correction
     */
    @GetMapping("/review")
    @RequirePermission(value = "engine-challenge.attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getAttemptReview",
            summary = "Revision del intento: resultado y detalle tecnico",
            description = "Devuelve el resultado academico del Motor y el detalle tecnico de la misma correccion "
                    + "que lo fijo, leida por su correction_id y no la ultima. La calidad y el veredicto tecnicos "
                    + "son de Practicos, no la nota academica. Nunca abre un intento.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Revision compuesta",
                    content = @Content(schema = @Schema(implementation = AttemptReviewResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Intento de otro alumno o curso no asignado",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "El intento no existe", content = @Content)
    })
    public ResponseEntity<AttemptReviewResponse> getReview(
            @Parameter(description = "Intento a revisar") @PathVariable UUID attemptId,
            @Parameter(description = "Idioma del feedback (es o en)")
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language,
            Authentication authentication) {
        CurrentUser caller = CurrentUser.from(authentication);
        return ResponseEntity.ok(feedback.review(attemptId, caller.id(), caller.organizationId(),
                hasRole(authentication, STUDENT_ROLE), requiresCourseAccess(authentication, caller), language));
    }

    /**
     * Reads the authoritative life outcome of an attempt for its current result revision.
     *
     * @param attemptId attempt to inspect
     * @param authentication identity propagated by the Gateway
     * @return the confirmed life outcome or PENDING while awaiting Accounting confirmation
     */
    @GetMapping("/life-outcome")
    @RequirePermission(value = "engine-challenge.attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getAttemptLifeOutcome",
            summary = "Resultado autoritativo de vidas del intento",
            description = "Devuelve el efecto neto de vidas confirmado por Accounting para la revision vigente del "
                    + "intento, o PENDING mientras no exista evidencia autoritativa para esa revision. Nunca infiere "
                    + "cero por banderas locales ni abre un intento.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Resultado de vidas del intento",
                    content = @Content(schema = @Schema(implementation = AttemptLifeOutcomeResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Intento de otro alumno o curso no asignado",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "El intento no existe", content = @Content)
    })
    public ResponseEntity<AttemptLifeOutcomeResponse> getLifeOutcome(
            @Parameter(description = "Intento a consultar") @PathVariable UUID attemptId,
            Authentication authentication) {
        CurrentUser caller = CurrentUser.from(authentication);
        boolean student = hasRole(authentication, STUDENT_ROLE);
        boolean courseAccess = requiresCourseAccess(authentication, caller);
        AttemptLifeOutcomeResponse outcome = lifeOutcomes.query(
                attemptId, caller.id(), caller.organizationId(), student, courseAccess);
        // Authorization and visibility were enforced by the query above; reconcile only a closed, unmasked attempt.
        if ((outcome.status() == AttemptLifeOutcomeStatus.PENDING
                || outcome.status() == AttemptLifeOutcomeStatus.UNVERIFIED) && outcome.resultRevision() != null
                && lifeReconciler.reconcile(attemptId)) {
            outcome = lifeOutcomes.query(attemptId, caller.id(), caller.organizationId(), student, courseAccess);
        }
        return ResponseEntity.ok(outcome);
    }

    /**
     * Reads the authoritative economic breakdown (lives, coins, items and account state) of an attempt.
     *
     * @param attemptId attempt to inspect
     * @param authentication identity propagated by the Gateway
     * @return economic breakdown or status marker (PENDING_CLOSURE, DISABLED, UNAVAILABLE, MISMATCH)
     */
    @GetMapping("/economic-breakdown")
    @RequirePermission(value = "engine-challenge.attempt.read", legacyRoles = {"STUDENT", "PROFESSOR", "ADMIN"})
    @PreAuthorize(GatewayPrincipal.PERSON)
    @Operation(
            operationId = "getAttemptEconomicBreakdown",
            summary = "Desglose economico autoritativo del intento",
            description = "Devuelve el desglose de vidas, monedas, items y estado actual de cuenta confirmado por "
                    + "Accounting para el intento. account_now se devuelve solo al alumno dueno del intento y es null "
                    + "para profesores y administradores. Responde PENDING_CLOSURE si el intento no cerro, DISABLED si "
                    + "el flag esta apagado, UNAVAILABLE si Accounting falla o MISMATCH si los datos no coinciden.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Desglose economico del intento",
                    content = @Content(schema = @Schema(implementation = AttemptEconomicBreakdownResponse.class))),
            @ApiResponse(responseCode = "401", description = "Identidad ausente o invalida", content = @Content),
            @ApiResponse(responseCode = "403", description = "Intento de otro alumno o curso no asignado",
                    content = @Content),
            @ApiResponse(responseCode = "404", description = "El intento no existe", content = @Content)
    })
    public ResponseEntity<AttemptEconomicBreakdownResponse> getEconomicBreakdown(
            @Parameter(description = "Intento a consultar") @PathVariable UUID attemptId,
            Authentication authentication) {
        CurrentUser caller = CurrentUser.from(authentication);
        boolean student = hasRole(authentication, STUDENT_ROLE);
        boolean courseAccess = requiresCourseAccess(authentication, caller);
        return ResponseEntity.ok(economicBreakdowns.query(
                attemptId, caller.id(), caller.organizationId(), student, courseAccess));
    }

    private static boolean requiresCourseAccess(Authentication authentication, CurrentUser caller) {
        return hasRole(authentication, PROFESSOR_ROLE)
                || (!hasRole(authentication, STUDENT_ROLE) && !caller.admin());
    }

    private static boolean hasRole(Authentication authentication, String role) {
        return authentication.getAuthorities().stream().anyMatch(authority -> role.equals(authority.getAuthority()));
    }
}

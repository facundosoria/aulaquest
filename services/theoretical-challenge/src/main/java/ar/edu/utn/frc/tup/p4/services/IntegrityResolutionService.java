package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionRequest;
import ar.edu.utn.frc.tup.p4.dtos.integrity.resolution.IntegrityResolutionResponse;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagResolutionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagResolutionRepository;
import ar.edu.utn.frc.tup.p4.services.impl.IntegrityAccessGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HU116 - El profesor resuelve una alerta de integridad: la descarta, anula la pregunta alertada o anula
 * el intento (contrato de HU115-117 con el front).
 *
 * <p>Descartar solo cambia el estado de la alerta. Anular pone en cero las preguntas afectadas, reconsolida
 * la nota con {@link GradeConsolidator} y la rectifica con {@link GradeRevisionService} y origen
 * {@code INTEGRITY}: el mismo camino que el cambio docente (HU34) y la revision de nota (HU54), con su
 * {@code CHALLENGE_GRADE_RECTIFIED} en la outbox. Todo ocurre en una transaccion: si algo falla, no cambia
 * nada.</p>
 *
 * <p>Una pregunta sin corregir no se anula desde aca: primero la corrige el profesor en la cola (HU36), para
 * que la cola no quede con filas pendientes de una pregunta ya resuelta.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrityResolutionService {

    /** Los estados de una alerta que todavia se pueden resolver. */
    private static final List<IntegrityFlagStatus> OPEN_STATUSES = List.of(IntegrityFlagStatus.OPEN,
            IntegrityFlagStatus.CONTACTED);

    /** Largo minimo del motivo para anular. */
    static final int MIN_ANNUL_REASON_LENGTH = 10;

    /** Puntaje que queda al anular una pregunta o un intento. */
    static final BigDecimal ANNULLED_POINTS = BigDecimal.ZERO.setScale(GradeConsolidator.GRADE_SCALE);

    /** Error de validacion: falta el motivo para anular. */
    static final String REASON_REQUIRED = "reason: integrity.reason.required";

    /** Error de validacion: el motivo supera el largo maximo. */
    static final String REASON_TOO_LONG = "reason: integrity.reason.too_long";

    /** Error de validacion: no se indico la decision. */
    static final String ACTION_REQUIRED = "action: integrity.action.required";

    /** Mensaje del 409 cuando la alerta ya no admite una decision. */
    static final String ALREADY_RESOLVED = "la alerta ya fue resuelta";

    /** Mensaje del 409 cuando la pregunta todavia no tiene puntaje para anular. */
    static final String ITEM_NOT_CORRECTED = "la pregunta todavia no fue corregida: corregila antes de anularla";

    /** Mensaje del 404 cuando la alerta no existe para esta evaluacion. */
    static final String FLAG_NOT_FOUND = "no existe la alerta";

    /** Mensaje del 404 cuando la pregunta alertada no pertenece a la evaluacion. */
    static final String ITEM_NOT_FOUND = "la pregunta no pertenece a la evaluacion";

    /** Mensaje del 409 de una evaluacion que ya no admite cambios de nota (HU82). */
    static final String EVALUATION_CLOSED = ManualGradingService.CORRECTION_EXPIRED;

    /** Autorizacion de la evaluacion y del profesor que la revisa (HU115-HU117). */
    private final IntegrityAccessGuard guard;

    /** La evaluacion, bloqueada antes de tocar su nota. */
    private final EvaluationRepository evaluations;

    /** El detalle por pregunta, que se pone en cero al anular. */
    private final EvaluationItemRepository details;

    /** Las alertas que se resuelven. */
    private final IntegrityFlagRepository flags;

    /** Los asientos inmutables de cada resolucion. */
    private final IntegrityFlagResolutionRepository resolutions;

    /** La unica cuenta de la nota. */
    private final GradeConsolidator consolidator;

    /** Rectifica la nota que el motor ya tiene, con origen INTEGRITY. */
    private final GradeRevisionService revisions;

    /** Mantiene los componentes automaticos al dia antes de tocar el puntaje. */
    private final RecalculationProcessor recalculations;

    /** Reloj de la aplicacion, en UTC. */
    private final Clock clock;

    /**
     * Resuelve una alerta de integridad de una evaluacion ya revisable por quien llama.
     *
     * <ul>
     *   <li>{@code DISMISS}: la alerta pasa a {@code DISMISSED}; la nota no cambia.</li>
     *   <li>{@code ANNUL_ITEM}: la pregunta alertada (todas las filas de esa version en la evaluacion) pasa a
     *   cero, sus alertas abiertas quedan {@code CONFIRMED} y la nota se rectifica si cambio.</li>
     *   <li>{@code ANNUL_ATTEMPT}: todas las preguntas pasan a cero, todas las alertas abiertas del intento
     *   quedan {@code CONFIRMED} y la nota se rectifica una sola vez.</li>
     * </ul>
     *
     * @param organizationId organization that owns the evaluation
     * @param evaluationId la evaluacion, no el intento del motor
     * @param flagId       la alerta a resolver
     * @param actorId      el profesor que trajo el gateway
     * @param request      la decision y su motivo
     * @return la alerta resuelta, las notas antes y despues y las alertas que cambiaron
     * @throws ResponseStatusException 400 si falta la decision o el motivo, 404 si no hay evaluacion o alerta
     *                                 para quien llama, 409 si la alerta ya fue resuelta o la evaluacion no admite
     *                                 cambios
     */
    @Transactional
    public IntegrityResolutionResponse resolve(final UUID organizationId, final UUID evaluationId,
                                               final UUID flagId, final String actorId,
                                               final IntegrityResolutionRequest request) {
        guard.authorizeCorrector(organizationId, evaluationId, actorId);
        final EvaluationEntity evaluation = evaluations.lockByIdAndOrganizationId(evaluationId, organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));
        if (request.action() == null) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "action", "integrity.action.required");
        }
        final IntegrityResolutionAction action = request.action();
        final String reason = normalizedReason(action, request.reason());
        final IntegrityFlagEntity flag = flags.findByIdAndEvaluationIdAndOrganizationIdAndDeletedAtIsNull(
                        flagId, evaluation.getId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, FLAG_NOT_FOUND));
        if (IntegrityFlagStatus.DISMISSED.equals(flag.getStatus()) || IntegrityFlagStatus.CONFIRMED.equals(flag.getStatus())) {
            throw new TheoryException(TheoryErrorCode.THEORY_INTEGRITY_FLAG_RESOLVED, ALREADY_RESOLVED);
        }

        final BigDecimal gradeBefore = evaluation.getGrade();
        final boolean dismiss = IntegrityResolutionAction.DISMISS == action;
        final List<IntegrityFlagEntity> targets;
        if (dismiss) {
            targets = List.of(flag);
        } else {
            if (EvaluationStatus.EXPIRED.equals(evaluation.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, EVALUATION_CLOSED);
            }
            recalculations.synchronize(evaluation);
            final boolean wholeAttempt = IntegrityResolutionAction.ANNUL_ATTEMPT == action;
            annul(evaluation, selectedItems(evaluation, organizationId, flag, wholeAttempt));
            targets = wholeAttempt
                    ? flags.findByEvaluationIdAndOrganizationIdAndStatusInAndDeletedAtIsNull(
                            evaluation.getId(), organizationId, OPEN_STATUSES)
                    : flags.findByEvaluationIdAndItemVersionIdAndOrganizationIdAndStatusInAndDeletedAtIsNull(
                            evaluation.getId(), flag.getItemVersionId(), organizationId, OPEN_STATUSES);
            settleGrade(evaluation, organizationId, reason, actorId);
            recalculations.synchronize(evaluation);
        }

        final IntegrityFlagStatus resolvedStatus = dismiss ? IntegrityFlagStatus.DISMISSED : IntegrityFlagStatus.CONFIRMED;
        final Instant now = clock.instant();
        final List<UUID> resolvedIds = targets.stream().map(IntegrityFlagEntity::getId).toList();
        for (final IntegrityFlagEntity target : targets) {
            target.setStatus(resolvedStatus);
            flags.save(target);
            resolutions.save(IntegrityFlagResolutionEntity.builder()
                    .id(UUID.randomUUID())
                    .flagId(target.getId())
                    .evaluationId(evaluation.getId())
                    .action(action)
                    .reason(reason)
                    .actorId(actorId)
                    .gradeBefore(gradeBefore)
                    .gradeAfter(evaluation.getGrade())
                    .resolvedAt(now)
                    .build());
        }
        log.info("[HU116] Alerta resuelta | evaluationId={} flagId={} action={} alertas={}",
                evaluation.getId(), flagId, action, resolvedIds.size());
        return new IntegrityResolutionResponse(flag.getId(), resolvedStatus, gradeBefore, evaluation.getGrade(), resolvedIds);
    }

    private List<EvaluationItemEntity> selectedItems(final EvaluationEntity evaluation, final UUID organizationId,
                                                     final IntegrityFlagEntity flag, final boolean wholeAttempt) {
        final List<EvaluationItemEntity> selected = wholeAttempt
                ? details.findByEvaluationIdAndOrganizationId(evaluation.getId(), organizationId)
                : details.findByEvaluationIdAndItemVersionIdAndOrganizationId(evaluation.getId(),
                        flag.getItemVersionId(), organizationId);
        if (selected.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ITEM_NOT_FOUND);
        }
        return selected;
    }

    /**
     * Pone en cero cada pregunta; una sin corregir corta la operacion antes de tocar nada.
     *
     * @param evaluation la evaluacion, para el log
     * @param items      las preguntas a anular
     */
    private static void annul(final EvaluationEntity evaluation, final List<EvaluationItemEntity> items) {
        for (final EvaluationItemEntity item : items) {
            if (item.getPointsObtained() == null) {
                throw new TheoryException(TheoryErrorCode.THEORY_INTEGRITY_ANNUL_NEEDS_CORRECTION, ITEM_NOT_CORRECTED);
            }
            item.updateManualScore(ANNULLED_POINTS);
            item.fixTeacherScore();
        }
        log.debug("[HU116] Preguntas anuladas | evaluationId={} cantidad={}", evaluation.getId(), items.size());
    }

    /**
     * Reconsolida la nota con el detalle completo y la rectifica si cambio. Mismo criterio que
     * {@code ManualGradingService.updateScore}: si el motor ya no toma la nota, solo cambia la local.
     *
     * @param evaluation la evaluacion bloqueada
     * @param organizationId organization that owns the evaluation
     * @param reason     el motivo de la rectificacion
     * @param actorId    quien anula, tal como lo trajo el gateway
     */
    private void settleGrade(final EvaluationEntity evaluation, final UUID organizationId,
                             final String reason, final String actorId) {
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(
                details.findByEvaluationIdAndOrganizationId(evaluation.getId(), organizationId));
        if (!consolidation.isComplete()) {
            return;
        }
        final GradeRevisionService.GradeConfirmation confirmation = revisions.confirm(evaluation,
                new GradeRevisionService.GradeChange(consolidation.total(), RectificationOrigin.INTEGRITY, reason,
                        actorId, null));
        if (confirmation.outcome() == GradeRevisionService.Outcome.NOT_FINAL) {
            evaluation.setGrade(consolidation.total());
        }
    }

    /**
     * El motivo sin espacios de los extremos, o {@code null} si no hay. Anular exige entre
     * {@link #MIN_ANNUL_REASON_LENGTH} y {@link CorrectionReasonLimits#INTEGRITY_MAX_LENGTH} unidades UTF-16;
     * descartar lo acepta opcional.
     *
     * @param action la decision
     * @param reason el motivo tal como lo mando el profesor
     * @return el motivo recortado, o {@code null} si no hay
     * @throws ResponseStatusException 400 si falta o es muy largo
     */
    private static String normalizedReason(final IntegrityResolutionAction action, final String reason) {
        final String trimmed = reason == null ? null : reason.trim();
        if (trimmed != null && trimmed.length() > CorrectionReasonLimits.INTEGRITY_MAX_LENGTH) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "reason", "integrity.reason.too_long",
                    Map.of("max", CorrectionReasonLimits.INTEGRITY_MAX_LENGTH), REASON_TOO_LONG, null);
        }
        final boolean annul = IntegrityResolutionAction.DISMISS != action;
        if (annul && (trimmed == null || trimmed.length() < MIN_ANNUL_REASON_LENGTH)) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "reason", "integrity.reason.required",
                    Map.of("min", MIN_ANNUL_REASON_LENGTH), REASON_REQUIRED, null);
        }
        return trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }
}

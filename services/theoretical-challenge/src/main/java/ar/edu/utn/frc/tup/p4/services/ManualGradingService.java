package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import lombok.RequiredArgsConstructor;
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
import java.util.function.Function;

/**
 * HU33: punto de dominio para HU36, luego de autorizar al profesor y validar la rubrica.
 * El bloqueo por evaluacion hace atomicos el ultimo puntaje, la nota y el evento unico.
 * CI-40: PENDING es interno; el acuse del motor mantiene FINAL/NO_ANSWERS.
 * HU31-S12/D5: la primera nota sale una sola vez como CHALLENGE_CORRECTED. HU54: si despues cambia,
 * {@link GradeRevisionService} la rectifica con su propio evento.
 * HU36 resuelve el UUID anonimo y HU34 registra la auditoria en la misma transaccion.
 */
@Service
@RequiredArgsConstructor
public class ManualGradingService {

    /**
     * HU82: mensaje de compatibilidad del 409 fuera de plazo; el codigo estable identifica la causa.
     */
    public static final String CORRECTION_EXPIRED = "vencio el plazo de correccion";

    /** Evaluaciones, bloqueadas antes de leer su detalle. */
    private final EvaluationRepository evaluations;

    /** Puntajes parciales de la evaluacion. */
    private final EvaluationItemRepository details;

    /** Evento escrito dentro de la misma transaccion. */
    private final CorrectionEventWriter events;

    /** HU82: el plazo se compara con la hora de la aplicacion, despues de tomar el bloqueo. */
    private final Clock clock;

    /** HU54: la unica cuenta de la nota, compartida con el recalculo. */
    private final GradeConsolidator consolidator;

    /** HU54: rectifica una nota que el motor ya tiene. */
    private final GradeRevisionService revisions;

    /** HU53: mantiene los componentes automaticos al dia antes de la confirmacion manual. */
    private final RecalculationProcessor recalculations;

    /** HU116: levanta las anulaciones de integridad vigentes cuando la nota cambia a mano. */
    private final IntegrityAnnulmentLiftService annulmentLifts;

    /**
     * Resultado de una modificacion de nota manual.
     *
     * @param evaluation     la evaluacion con su nota consolidada
     * @param previousPoints la nota que tenia la pregunta antes de la modificacion, leida bajo bloqueo
     * @param modified       si la nota realmente cambio respecto a la previa
     * @param pointsObtained el puntaje resuelto con el maximo vigente bajo bloqueo
     */
    public record ManualCorrectionUpdate(EvaluationEntity evaluation, BigDecimal previousPoints, boolean modified,
                                          BigDecimal pointsObtained) {
    }

    /**
     * Resultado del asiento de un puntaje manual por primera vez (HU33, HU34).
     *
     * @param evaluation la evaluacion con su nota y estado actualizado
     * @param modified   si la nota realmente se asento o ya tenia el mismo valor bajo bloqueo
     * @param pointsObtained puntaje decidido bajo bloqueo, incluido el maximo vigente de una sugerencia
     */
    public record ManualCorrectionRecord(EvaluationEntity evaluation, boolean modified, BigDecimal pointsObtained) {
    }

    /**
     * Guarda una correccion manual y finaliza cuando ya no quedan preguntas pendientes.
     * Repetir el mismo puntaje no cambia nada; cambiar una pregunta finalizada da 409.
     * HU36 debe comprobar rol y pertenencia antes de invocar este metodo interno.
     *
     * @param evaluationId la evaluacion, no el intento del motor
     * @param contentItemId la pregunta del contenido, no la version del banco
     * @param points el puntaje manual, entre cero y el asignado, con hasta dos decimales
     * @return el resultado con la evaluacion y si hubo asiento efectivo de la nota
     */
    @Transactional
    public ManualCorrectionRecord recordScore(final UUID evaluationId, final Long contentItemId, final BigDecimal points) {
        return recordScore(evaluationId, contentItemId, ignored -> points, false);
    }

    /**
     * HU53/HU91: calcula y asienta la sugerencia despues de sincronizar, sin otro recalculo entre ambos pasos.
     * @param evaluationId evaluacion de la correccion autorizada
     * @param contentItemId pregunta del contenido
     * @param score D21: fraccion sugerida de 0 a 1 ({@link SuggestedScore#fraction}: el {@code score} de la IA o la
     *              cobertura de una parcial lexica); si viene, manda y vale esa fraccion del maximo vigente;
     *              {@code null} cae en la decision binaria
     * @param correct la decision binaria que se usa solo cuando no hay {@code score}: correcta vale el maximo
     *                vigente, incorrecta cero
     * @return puntaje realmente asentado y estado final
     */
    @Transactional
    public ManualCorrectionRecord recordSuggestedScore(final UUID evaluationId, final Long contentItemId,
                                                       final Double score, final boolean correct) {
        return recordScore(evaluationId, contentItemId,
                item -> SuggestedScore.points(item.getPointsAssigned(), score, correct), true);
    }

    private ManualCorrectionRecord recordScore(final UUID evaluationId, final Long contentItemId,
                                               final Function<EvaluationItemEntity, BigDecimal> decide,
                                               final boolean suggestion) {
        final EvaluationEntity evaluation = evaluations.lockById(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));
        recalculations.synchronize(evaluation);
        if (suggestion) {
            recalculations.requireCompatible(evaluation);
        }
        final List<EvaluationItemEntity> items = details.findByEvaluationId(evaluationId);
        final EvaluationItemEntity item = items.stream()
                .filter(candidate -> candidate.getContentItemId().equals(contentItemId))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "la pregunta no pertenece a la evaluacion"));
        final BigDecimal points = decide.apply(item);
        if (item.getPointsObtained() != null && points != null && item.getPointsObtained().compareTo(points) == 0) {
            return new ManualCorrectionRecord(evaluation, false, points);
        }
        // HU82: se mira con la evaluacion bloqueada, asi el barrido y el profesor no se cruzan.
        if (EvaluationStatus.EXPIRED.equals(evaluation.getStatus()) || isOverdue(evaluation)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED, CORRECTION_EXPIRED);
        }
        if (!EvaluationStatus.PENDING.equals(evaluation.getStatus()) || item.getPointsObtained() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "la correccion ya esta finalizada");
        }
        try {
            item.recordManualScore(points);
        } catch (IllegalArgumentException ex) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "points", "correction.points.invalid",
                    Map.of("min", BigDecimal.ZERO, "max", item.getPointsAssigned()), ex.getMessage(), ex);
        }
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(items);
        if (consolidation.isComplete()) {
            recalculations.requireCompatible(evaluation);
            evaluation.setGrade(consolidation.total());
            evaluation.setStatus(EvaluationStatus.FINAL);
            events.write(evaluation);
        }
        return new ManualCorrectionRecord(evaluation, true, points);
    }

    /**
     * Actualiza un puntaje manual ya asentado y recalcula la nota de la evaluacion (HU34).
     * Valida el motivo bajo bloqueo si el puntaje difiere de la nota previa (HU34-CA2).
     * Decision del usuario 2026-10-25: fija la autoridad docente de esta respuesta para HU53 (CI-70).
     *
     * <p>HU54 (contrato G04-Motor v0.4, §4.3): si el motor ya tiene la nota y el total cambia, es una
     * rectificacion con este motivo y este profesor. Si el total no cambia, queda solo la auditoria de
     * la pregunta (HU34). Antes de la primera nota, o si el motor ya no la toma, solo cambia la nota local.</p>
     *
     * <p>O-6: si la nota vigente es un ajuste total del profesor, se conserva: el puntaje de la pregunta se
     * guarda y se audita, pero la nota no se reconsolida. Vale igual para la apelacion y la correccion
     * masiva, que pasan por aca.</p>
     *
     * @param evaluationId  la evaluacion, no el intento del motor
     * @param contentItemId la pregunta del contenido, no la version del banco
     * @param points        el nuevo puntaje manual, entre cero y el asignado, con hasta dos decimales
     * @param reason        el motivo de la modificacion; es opcional y, si falta, la rectificacion usa un texto estandar
     * @param teacherId     el profesor que modifica, tal como lo trajo el gateway
     * @return el resultado con la evaluacion, el puntaje previo bajo bloqueo y si hubo modificacion real
     * @throws ResponseStatusException 404 si no existe la evaluacion o la pregunta, 409 si la pregunta
     *                                 no habia sido corregida previamente
     */
    @Transactional
    public ManualCorrectionUpdate updateScore(final UUID evaluationId, final Long contentItemId,
                                              final BigDecimal points, final String reason, final String teacherId) {
        return updateScore(evaluationId, contentItemId, ignored -> points, reason, teacherId);
    }

    /**
     * COR-01 / HU56: resuelve FULL_SCORE luego del bloqueo y la sincronizacion de ponderaciones.
     * @param evaluationId evaluacion autorizada
     * @param contentItemId pregunta a rectificar
     * @param reason motivo docente
     * @param teacherId docente autenticado
     * @return puntaje vigente y resultado de la rectificacion
     */
    @Transactional
    public ManualCorrectionUpdate updateFullScore(final UUID evaluationId, final Long contentItemId,
                                                  final String reason, final String teacherId) {
        return updateScore(evaluationId, contentItemId, EvaluationItemEntity::getPointsAssigned, reason, teacherId);
    }

    private ManualCorrectionUpdate updateScore(final UUID evaluationId, final Long contentItemId,
                                               final Function<EvaluationItemEntity, BigDecimal> decide,
                                               final String reason, final String teacherId) {
        final EvaluationEntity evaluation = evaluations.lockById(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));
        recalculations.synchronize(evaluation);
        final List<EvaluationItemEntity> items = details.findByEvaluationId(evaluationId);
        final EvaluationItemEntity item = items.stream()
                .filter(candidate -> candidate.getContentItemId().equals(contentItemId))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "la pregunta no pertenece a la evaluacion"));

        final BigDecimal points = decide.apply(item);
        final BigDecimal previousPoints = item.getPointsObtained();
        if (previousPoints == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "la pregunta todavia no fue corregida");
        }
        if (points != null && previousPoints.compareTo(points) == 0) {
            return new ManualCorrectionUpdate(evaluation, previousPoints, false, points);
        }
        // HU82: una entrega vencida queda congelada, tambien para corregir lo ya asentado. Una FINAL
        // en plazo se sigue pudiendo modificar (HU34): el motor ya tomo su primera nota.
        if (EvaluationStatus.EXPIRED.equals(evaluation.getStatus()) || isOverdue(evaluation)) {
            throw new TheoryException(TheoryErrorCode.THEORY_CORRECTION_DEADLINE_PASSED, CORRECTION_EXPIRED);
        }

        try {
            item.updateManualScore(points);
            item.fixTeacherScore();
        } catch (IllegalArgumentException ex) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "points", "correction.points.invalid",
                    Map.of("min", BigDecimal.ZERO, "max", item.getPointsAssigned()), ex.getMessage(), ex);
        }

        // O-6: la nota total que el profesor fijo a mano manda sobre el desglose. Cambiar una pregunta deja su
        // puntaje y su auditoria, pero no reconsolida: el profesor la cambia con un nuevo ajuste total.
        final boolean keepsManualTotal = revisions.hasManualTotalGrade(evaluation);
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(items);
        if (!keepsManualTotal && consolidation.isComplete()) {
            final GradeRevisionService.GradeConfirmation confirmation = revisions.confirm(evaluation,
                    new GradeRevisionService.GradeChange(consolidation.total(), RectificationOrigin.MANUAL_UPDATE,
                            CorrectionReasons.orDefault(reason), teacherId, null));
            if (confirmation.outcome() == GradeRevisionService.Outcome.NOT_FINAL) {
                evaluation.setGrade(consolidation.total());
            } else if (confirmation.outcome() == GradeRevisionService.Outcome.RECTIFIED) {
                // D26: corregir una pregunta levanta solo su anulacion por pregunta, no la del intento entero.
                annulmentLifts.liftQuestionByRectification(evaluation, item.getContentItemId(),
                        confirmation.auditId(), teacherId);
            }
        }
        // HU53/HU54: el cambio docente tiene su propio motivo y origen antes de resolver la incompatibilidad.
        recalculations.synchronize(evaluation);
        return new ManualCorrectionUpdate(evaluation, previousPoints, true, item.getPointsObtained());
    }

    /**
     * HU82: si ya paso el vencimiento de una entrega que todavia espera al profesor, aunque el
     * barrido no la haya marcado. Una entrega sin vencimiento no vence aca: la cierra el motor.
     *
     * @param evaluation la evaluacion bloqueada
     * @return {@code true} si el puntaje llega tarde
     */
    private boolean isOverdue(final EvaluationEntity evaluation) {
        final Instant cutoff = teacherCutoff(evaluation);
        return EvaluationStatus.PENDING.equals(evaluation.getStatus()) && cutoff != null
                && !clock.instant().isBefore(cutoff);
    }

    /**
     * HU96: hasta cuando el profesor puede poner o cambiar notas de una entrega {@code PENDING}. Para una
     * entrega de la HU96 es {@code finalize_at}, cuando el sistema asienta las sugerencias de la IA; para una
     * anterior sigue siendo el vencimiento de la HU82.
     *
     * @param evaluation la evaluacion
     * @return el corte, o {@code null} si la entrega no vence
     */
    public static Instant teacherCutoff(final EvaluationEntity evaluation) {
        return evaluation.getFinalizeAt() != null ? evaluation.getFinalizeAt() : evaluation.getCorrectionDueAt();
    }

    /**
     * HU96-CA2: asienta el puntaje sugerido por la IA de una respuesta, sin el profesor, y consolida la nota
     * cuando ya no queda nada pendiente. Lo usa solo el finalizador de la HU96, con la evaluacion ya bloqueada
     * en su transaccion.
     *
     * <p>No aplica el corte del profesor ({@link #teacherCutoff}): el finalizador corre justamente desde ese
     * corte y, si el servicio estuvo caido, tambien despues del vencimiento de la HU82. En su lugar exige que
     * el motor todavia no haya cerrado el intento: sin {@code engine_expired_at} ni {@code engine_rejected_at},
     * y antes de {@code engine_due_at} (respuesta del G09, 18/10).</p>
     *
     * @param evaluation    la evaluacion, ya bloqueada por quien llama
     * @param contentItemId la pregunta del contenido
     * @param points        el puntaje sugerido, entre cero y el asignado
     * @return el resultado, con la evaluacion en {@code FINAL} si fue la ultima respuesta
     * @throws IllegalStateException si la evaluacion ya no admite el asiento
     */
    public ManualCorrectionRecord recordSystemScore(final EvaluationEntity evaluation, final Long contentItemId,
                                                   final BigDecimal points) {
        return recordSystemScore(evaluation, contentItemId, ignored -> points, false);
    }

    /**
     * HU53/HU96: acepta la sugerencia con el maximo sincronizado y conserva el bloqueo del finalizador.
     * @param evaluation evaluacion ya bloqueada por el finalizador
     * @param contentItemId pregunta pendiente
     * @param score D21: fraccion sugerida de 0 a 1 ({@link SuggestedScore#fraction}); {@code null} usa la decision
     *              binaria
     * @param correct decision sugerida
     * @return puntaje realmente asentado y estado final
     */
    public ManualCorrectionRecord recordSystemSuggestedScore(final EvaluationEntity evaluation, final Long contentItemId,
                                                            final Double score, final boolean correct) {
        return recordSystemScore(evaluation, contentItemId,
                item -> SuggestedScore.points(item.getPointsAssigned(), score, correct), true);
    }

    private ManualCorrectionRecord recordSystemScore(final EvaluationEntity evaluation, final Long contentItemId,
                                                     final Function<EvaluationItemEntity, BigDecimal> decide,
                                                     final boolean suggestion) {
        if (!acceptsSystemScore(evaluation, clock.instant())) {
            throw new IllegalStateException("HU96: la evaluacion ya no admite el asiento del sistema");
        }
        recalculations.synchronize(evaluation);
        if (suggestion) {
            recalculations.requireCompatible(evaluation);
        }
        final List<EvaluationItemEntity> items = details.findByEvaluationId(evaluation.getId());
        final EvaluationItemEntity item = items.stream()
                .filter(candidate -> candidate.getContentItemId().equals(contentItemId))
                .findFirst().orElseThrow(() -> new IllegalStateException("HU96: la pregunta no pertenece a la evaluacion"));
        if (item.getPointsObtained() != null) {
            throw new IllegalStateException("HU96: la IA no pisa una nota ya asentada");
        }
        final BigDecimal points = decide.apply(item);
        item.recordManualScore(points);
        final GradeConsolidator.Consolidation consolidation = consolidator.consolidate(items);
        if (consolidation.isComplete()) {
            recalculations.requireCompatible(evaluation);
            evaluation.setGrade(consolidation.total());
            evaluation.setStatus(EvaluationStatus.FINAL);
            events.write(evaluation);
        }
        return new ManualCorrectionRecord(evaluation, true, points);
    }

    /**
     * HU96: si el sistema todavia puede asentar notas en una entrega: sigue {@code PENDING}, el motor no la
     * vencio ni la rechazo y no paso su plazo real.
     *
     * @param evaluation la evaluacion bloqueada
     * @param now        el instante
     * @return {@code true} si el motor todavia toma la nota
     */
    public static boolean acceptsSystemScore(final EvaluationEntity evaluation, final Instant now) {
        return EvaluationStatus.PENDING.equals(evaluation.getStatus())
                && evaluation.getEngineExpiredAt() == null && evaluation.getEngineRejectedAt() == null
                && evaluation.getEngineDueAt() != null && now.isBefore(evaluation.getEngineDueAt());
    }
}

package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasonLimits;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HU54 - Confirma el cambio de una nota que el motor ya tiene (contrato G04-Motor v0.5, §4.3).
 *
 * <p>Es el unico punto que crea una revision academica: lo llaman el cambio docente (HU34) y el
 * recalculo (HU53). En una sola transaccion, la del llamador, guarda la nota, la revision, el asiento
 * inmutable y {@code CHALLENGE_GRADE_RECTIFIED} en la outbox. Si algo falla no queda una nota sin su
 * asiento o sin su evento. Cambia D5 (HU31-S12): la primera nota sigue saliendo una sola vez como
 * {@code CHALLENGE_CORRECTED}, pero un cambio posterior ya no queda solo en G04.</p>
 *
 * <p>No toma el bloqueo ni lee el detalle para calcular: el llamador ya bloqueo la evaluacion con
 * {@code EvaluationRepository.lockById}, actualizo el detalle y consolido la nota con
 * {@link GradeConsolidator}. Bloquear otra vez o abrir otra transaccion podria separar el detalle de
 * la nota ante un rollback.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GradeRevisionService {

    /** Los asientos inmutables de rectificacion. */
    private final GradeRectificationRepository rectifications;

    /** Las preparaciones de recalculo: guardan que el profesor eligio la nota calculada. */
    private final EvaluationRevisionRepository preparations;

    /** El detalle por pregunta, para guardarlo con el asiento. */
    private final EvaluationItemRepository details;

    /** El evento, escrito en la misma transaccion. */
    private final CorrectionEventWriter events;

    /** Para guardar el detalle como texto JSON. */
    private final JsonMapper mapper;

    /** Reloj de la aplicacion, en UTC. */
    private final Clock clock;

    /**
     * Confirma la nota nueva de una evaluacion ya bloqueada.
     *
     * <ul>
     *   <li>{@code NOT_FINAL}: el motor todavia no tiene nota (pendiente de un profesor, vencida o
     *   rechazada). No toca nada: no se rectifica una nota inexistente (§4.3).</li>
     *   <li>{@code UNCHANGED}: la nota es la misma. No hay revision, asiento ni evento (§3.1).</li>
     *   <li>{@code RECTIFIED}: suma uno a la revision, guarda el asiento y el evento y actualiza la nota.</li>
     * </ul>
     *
     * @param lockedEvaluation la evaluacion, bloqueada por el llamador en esta transaccion
     * @param change           la nota nueva y quien y por que la cambia
     * @return que paso, con la revision vigente y el asiento si hubo rectificacion
     * @throws IllegalArgumentException si la nota esta fuera de rango, faltan motivo o actor o el motivo excede T10
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GradeConfirmation confirm(final EvaluationEntity lockedEvaluation, final GradeChange change) {
        final BigDecimal grade = validGrade(change);
        if (!lockedEvaluation.hasRecoverableGrade()) {
            return new GradeConfirmation(Outcome.NOT_FINAL, lockedEvaluation.getGradeRevision(), null);
        }
        if (grade.compareTo(lockedEvaluation.getGrade()) == 0) {
            return new GradeConfirmation(Outcome.UNCHANGED, lockedEvaluation.getGradeRevision(), null);
        }
        final Instant now = clock.instant();
        final GradeRectificationEntity rectification = rectifications.save(GradeRectificationEntity.builder()
                .id(UUID.randomUUID())
                .evaluationId(lockedEvaluation.getId())
                .gradeRevision(lockedEvaluation.getGradeRevision() + 1)
                .previousGrade(lockedEvaluation.getGrade())
                .newGrade(grade)
                .origin(change.origin())
                .reason(change.reason().trim())
                .actorId(change.actorId())
                .recalculationId(change.recalculationId())
                .itemsSnapshot(snapshotOf(details.findByEvaluationId(lockedEvaluation.getId())))
                .rectifiedAt(now)
                .build());
        lockedEvaluation.setGrade(grade);
        lockedEvaluation.setGradeRevision(rectification.getGradeRevision());
        events.writeGradeRectified(lockedEvaluation, rectification);
        log.info("[HU54] Nota rectificada | evaluationId={} revision={} origin={} auditId={}",
                lockedEvaluation.getId(), rectification.getGradeRevision(), change.origin(), rectification.getId());
        return new GradeConfirmation(Outcome.RECTIFIED, rectification.getGradeRevision(), rectification.getId());
    }

    /**
     * O-6: identifica la autoridad de la nota vigente bajo el bloqueo de la evaluacion.
     * @param lockedEvaluation evaluacion bloqueada
     * @return si la nota vigente la fijo el profesor a mano
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public boolean hasManualTotalGrade(final EvaluationEntity lockedEvaluation) {
        return isManuallyAdjusted(lockedEvaluation);
    }

    /**
     * Regla unica de {@code manually_adjusted}: la rectificacion de la revision vigente es un ajuste total del
     * profesor y el profesor no eligio despues la nota calculada. Elegirla con la misma nota no suma revision
     * ni evento (§3.1), asi que esa eleccion queda en la preparacion del conflicto. Vale para el alumno, el
     * profesor, el recalculo y la correccion manual.
     * @param evaluation la evaluacion
     * @return si la nota vigente la fijo el profesor a mano
     */
    @Transactional(readOnly = true)
    public boolean isManuallyAdjusted(final EvaluationEntity evaluation) {
        return evaluation.hasRecoverableGrade()
                && rectifications.findByEvaluationIdAndGradeRevision(evaluation.getId(), evaluation.getGradeRevision())
                        .map(row -> row.getOrigin() == RectificationOrigin.TOTAL_ADJUSTMENT).orElse(false)
                && !preparations.existsCalculatedChoice(evaluation.getId(), evaluation.getGradeRevision());
    }

    private static BigDecimal validGrade(final GradeChange change) {
        final BigDecimal grade = change.newGrade();
        if (grade == null || grade.signum() < 0 || grade.compareTo(GradeConsolidator.MAX_GRADE) > 0
                || grade.stripTrailingZeros().scale() > GradeConsolidator.GRADE_SCALE) {
            throw new IllegalArgumentException("HU54: la nota tiene que ir de 0 a 100 con hasta dos decimales");
        }
        if (change.origin() == null || change.reason() == null || change.reason().isBlank()
                || change.actorId() == null || change.actorId().isBlank()) {
            throw new IllegalArgumentException("HU54: una rectificacion necesita origen, motivo y actor");
        }
        if (change.reason().codePointCount(0, change.reason().length()) > CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS) {
            throw new IllegalArgumentException("HU54: el motivo admite hasta "
                    + CorrectionReasonLimits.MANUAL_MAX_CODE_POINTS + " caracteres");
        }
        return grade.setScale(GradeConsolidator.GRADE_SCALE);
    }

    private String snapshotOf(final List<EvaluationItemEntity> items) {
        return mapper.writeValueAsString(items.stream()
                .map(item -> new ItemSnapshot(item.getContentItemId(), item.getPointsAssigned(), item.getPointsObtained()))
                .toList());
    }

    /**
     * Una pregunta tal como quedo en la revision.
     *
     * @param contentItemId  la pregunta del contenido
     * @param pointsAssigned cuanto vale
     * @param pointsObtained cuanto obtuvo
     */
    private record ItemSnapshot(@JsonProperty("content_item_id") Long contentItemId,
                                @JsonProperty("points_assigned") BigDecimal pointsAssigned,
                                @JsonProperty("points_obtained") BigDecimal pointsObtained) {
    }

    /**
     * El cambio a confirmar.
     *
     * @param newGrade        la nota consolidada nueva, de 0 a 100 con hasta 2 decimales
     * @param origin          que lo origina
     * @param reason          el motivo, obligatorio
     * @param actorId         quien lo origina, tal como lo trajo el gateway
     * @param recalculationId HU53: el trabajo de recalculo; {@code null} si lo cambia un profesor
     */
    public record GradeChange(BigDecimal newGrade, RectificationOrigin origin, String reason, String actorId,
                              UUID recalculationId) {
    }

    /**
     * Lo que paso al confirmar.
     *
     * @param outcome       el resultado
     * @param gradeRevision la revision vigente despues de confirmar
     * @param auditId       el asiento creado; {@code null} salvo en {@code RECTIFIED}
     */
    public record GradeConfirmation(Outcome outcome, int gradeRevision, UUID auditId) {
    }

    /** El resultado de una confirmacion. */
    public enum Outcome {

        /** El motor todavia no tiene nota: no hay nada que rectificar. */
        NOT_FINAL,

        /** La nota no cambio. */
        UNCHANGED,

        /** La nota cambio y se creo una revision. */
        RECTIFIED
    }
}

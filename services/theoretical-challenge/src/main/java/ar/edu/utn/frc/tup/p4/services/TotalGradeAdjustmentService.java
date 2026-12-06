package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.corrections.AdjustedTotalGradeResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.models.CorrectionReasons;
import ar.edu.utn.frc.tup.p4.models.RectificationOrigin;
import ar.edu.utn.frc.tup.p4.models.RevisionStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRevisionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * D-H - El profesor fija la nota total de un intento ya corregido.
 *
 * <p>No toca el desglose por pregunta: la nota manual es una revision mas (origen
 * {@code TOTAL_ADJUSTMENT}) con la nota anterior, la nueva, el motivo y el profesor. Puede subir o
 * bajar, tambien por encima de lo que dan las respuestas. Pasa por {@link GradeRevisionService}, asi
 * que Motor y Accounting la reciben como cualquier otra rectificacion (HU54).</p>
 *
 * <p>Se llega al intento entregado ({@link #adjustForAttempt}), tenga o no filas en la cola manual: un intento
 * 100 % autocorregido no tiene ninguna.</p>
 */
@Service
@RequiredArgsConstructor
public class TotalGradeAdjustmentService {

    /** La escala interna de la nota, la que recibe el motor. */
    private static final BigDecimal INTERNAL_SCALE = new BigDecimal("100");

    /** Decimales de la nota (CI-69). */
    private static final int GRADE_DECIMALS = 2;

    /** Mensaje del 404 cuando el intento entregado no existe o se dio de baja. */
    private static final String ATTEMPT_NOT_FOUND = "no existe el intento entregado";

    /** Mensaje del 404 cuando el contenido del intento no existe o se dio de baja. */
    private static final String CONTENT_NOT_FOUND = "no existe el contenido";

    /** La evaluacion, que se bloquea para cambiarle la nota. */
    private final EvaluationRepository evaluations;

    /** Para conocer la escala (10 o 100) del cuestionario. */
    private final ContentRepository contents;

    /** Quien puede asentar notas en el curso del contenido. */
    private final ContentAccessGuard access;

    /** El unico punto que confirma una revision de nota (HU54). */
    private final GradeRevisionService revisions;

    /** Los candidatos de recalculo de la evaluacion, para re-basar un conflicto abierto (O-6). */
    private final EvaluationRevisionRepository preparations;

    /** Levanta las anulaciones de integridad vigentes cuando la nota cambia a mano (HU116). */
    private final IntegrityAnnulmentLiftService annulmentLifts;

    /**
     * Fija la nota total de un intento entregado, sin pasar por una correccion manual. Es el camino para
     * un intento 100 % autocorregido, que no tiene filas en la cola.
     *
     * @param organizationId HU112: caller organization
     * @param teacherId el profesor que trajo el gateway
     * @param attemptId el intento entregado (el id de entrega de la evaluacion)
     * @param grade     la nota en la escala del cuestionario, de 0 al maximo con hasta 2 decimales
     * @param reason    el motivo, opcional
     * @return la nota vigente y si cambio
     * @throws ResponseStatusException  404 si no existe el intento entregado o su contenido, 400 si la nota
     *                                  excede la escala, 409 si el motor todavia no tiene nota
     * @throws ResponseStatusException 403 si el docente del curso no puede corregir
     */
    @Transactional
    public AdjustedTotalGradeResponse adjustForAttempt(final UUID organizationId, final String teacherId,
                                                        final UUID attemptId,
                                                       final BigDecimal grade, final String reason) {
        // Solo el id y el contenido: la entidad se carga por primera vez bajo el bloqueo (adjustLocked).
        final EvaluationRepository.DeliveryRef delivered = evaluations
                .findRefByDeliveryIdAndOrganizationId(attemptId, organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, ATTEMPT_NOT_FOUND));
        final ContentEntity content = contents.findByIdAndOrganizationIdAndDeletedAtIsNull(
                        delivered.contentId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, CONTENT_NOT_FOUND));
        access.requireCorrector(content, teacherId);
        return adjustLocked(delivered.id(), organizationId, grade, reason, teacherId);
    }

    /**
     * La parte comun de los dos caminos: bloquea la evaluacion, valida la nota contra la escala y la
     * registra como revision TOTAL_ADJUSTMENT. Quien llama ya verifico la autoria del contenido.
     *
     * @param evaluationId la evaluacion del intento
     * @param organizationId organizacion propietaria del contenido
     * @param grade        la nota en la escala del cuestionario
     * @param reason       el motivo, opcional
     * @param teacherId    el profesor que ajusta
     * @return la nota vigente y si cambio
     */
    private AdjustedTotalGradeResponse adjustLocked(final UUID evaluationId, final UUID organizationId,
                                                    final BigDecimal grade,
                                                    final String reason, final String teacherId) {
        final EvaluationEntity evaluation = evaluations.lockById(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));
        final int scale = contents.findGradeScaleByIdAndOrganizationId(evaluation.getContentId(), organizationId)
                .orElse(ContentEntity.DEFAULT_GRADE_SCALE);
        final BigDecimal maxInScale = BigDecimal.valueOf(scale);
        if (grade.compareTo(maxInScale) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "la nota no puede superar " + scale + " en la escala del cuestionario");
        }
        // HU71: en escala 10 el profesor escribe sobre 10 y se guarda de 0 a 100.
        final BigDecimal internal = grade.multiply(INTERNAL_SCALE).divide(maxInScale, GRADE_DECIMALS, RoundingMode.HALF_UP);

        final GradeRevisionService.GradeConfirmation confirmation = revisions.confirm(evaluation,
                new GradeRevisionService.GradeChange(internal, RectificationOrigin.TOTAL_ADJUSTMENT,
                        CorrectionReasons.orDefault(reason), teacherId, null));
        if (confirmation.outcome() == GradeRevisionService.Outcome.NOT_FINAL) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "el motor todavia no tiene nota para este intento");
        }
        final boolean rectified = confirmation.outcome() == GradeRevisionService.Outcome.RECTIFIED;
        if (rectified) {
            rebasePendingConflicts(evaluation, confirmation.gradeRevision());
            annulmentLifts.liftByRectification(evaluation, confirmation.auditId(), teacherId);
        }
        return new AdjustedTotalGradeResponse(evaluation.getGrade(), confirmation.gradeRevision(),
                confirmation.auditId(), rectified);
    }

    /**
     * O-6: un conflicto de nota total que sigue abierto se apoya en la revision que acaba de cambiar. Como
     * reajustar el total no toca el desglose, el candidato sigue valiendo: se re-basa a la revision nueva en
     * vez de dejarlo huerfano, para que el profesor lo pueda resolver y el recalculo no se pierda.
     *
     * @param evaluation    la evaluacion bloqueada
     * @param newRevision   la revision que dejo el ajuste
     */
    private void rebasePendingConflicts(final EvaluationEntity evaluation, final int newRevision) {
        preparations.findUnfinished(evaluation.getId()).stream()
                .filter(work -> RevisionStatus.INCOMPATIBLE.equals(work.getStatus())
                        && RevisionStatus.TOTAL_ADJUSTMENT_CONFLICT.equals(work.getIncompatibleItems()))
                .forEach(work -> work.setBaseGradeRevision(newRevision));
    }
}

package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityAnnulmentLiftEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagResolutionEntity;
import ar.edu.utn.frc.tup.p4.models.IntegrityResolutionAction;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityAnnulmentLiftRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagResolutionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Levanta las anulaciones de integridad vigentes de un intento cuando el profesor rectifica su nota a mano.
 *
 * <p>Lo llaman solo los caminos manuales (ajuste total, correccion de una pregunta y eleccion del calculado),
 * y solo si la rectificacion cambio la nota. El flujo de integridad (HU116) y el recalculo automatico no lo
 * llaman: una anulacion no se levanta por si misma. El levantamiento queda en la misma transaccion que la
 * rectificacion y no restaura puntajes: las preguntas en cero siguen en cero hasta que el profesor las cambie.</p>
 *
 * <p>Decision D26 (HU116): la rectificacion manual levanta la anulacion; el asiento de la resolucion no cambia.
 * Ver {@code docs/app_doc/hu116-resolver-alertas.md}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrityAnnulmentLiftService {

    /** Las acciones que dejan preguntas en cero por integridad. */
    private static final List<IntegrityResolutionAction> ANNULS =
            List.of(IntegrityResolutionAction.ANNUL_ITEM, IntegrityResolutionAction.ANNUL_ATTEMPT);

    /** Las anulaciones de la evaluacion, para saber cuales siguen vigentes. */
    private final IntegrityFlagResolutionRepository resolutions;

    /** La bitacora de levantamientos, append-only. */
    private final IntegrityAnnulmentLiftRepository lifts;

    /** Reloj de la aplicacion, en UTC. */
    private final Clock clock;

    /**
     * Levanta cada anulacion vigente de la evaluacion, con la rectificacion y el profesor que la hizo.
     *
     * @param lockedEvaluation la evaluacion, ya bloqueada por quien llama en esta transaccion
     * @param rectificationId  la rectificacion de nota que levanta las anulaciones
     * @param actorId          el profesor que rectifico, tal como lo trajo el gateway
     * @return cuantas anulaciones se levantaron; 0 si el intento no tenia anulaciones vigentes
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int liftByRectification(final EvaluationEntity lockedEvaluation, final UUID rectificationId,
                                   final String actorId) {
        return lift(lockedEvaluation, rectificationId, actorId,
                resolutions.findVigentesByEvaluationIdAndActionIn(lockedEvaluation.getId(), ANNULS));
    }

    /**
     * D26: la rectificacion de una sola pregunta levanta solo su anulacion por pregunta (ANNUL_ITEM). Una
     * anulacion del intento entero sigue vigente hasta el ajuste total o la nota calculada.
     *
     * @param lockedEvaluation la evaluacion, ya bloqueada por quien llama en esta transaccion
     * @param contentItemId    la pregunta del intento que el profesor corrigio
     * @param rectificationId  la rectificacion de nota que levanta la anulacion
     * @param actorId          el profesor que rectifico
     * @return cuantas anulaciones de esa pregunta se levantaron
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public int liftQuestionByRectification(final EvaluationEntity lockedEvaluation, final Long contentItemId,
                                           final UUID rectificationId, final String actorId) {
        return lift(lockedEvaluation, rectificationId, actorId, resolutions.findVigentesItemByContentItem(
                lockedEvaluation.getId(), contentItemId, IntegrityResolutionAction.ANNUL_ITEM));
    }

    private int lift(final EvaluationEntity lockedEvaluation, final UUID rectificationId, final String actorId,
                     final List<IntegrityFlagResolutionEntity> vigentes) {
        final Instant now = clock.instant();
        for (final IntegrityFlagResolutionEntity resolution : vigentes) {
            lifts.save(IntegrityAnnulmentLiftEntity.builder()
                    .id(UUID.randomUUID())
                    .resolutionId(resolution.getId())
                    .rectificationId(rectificationId)
                    .liftedBy(actorId)
                    .liftedAt(now)
                    .build());
        }
        if (!vigentes.isEmpty()) {
            log.info("[HU116] Anulacion levantada por rectificacion | evaluationId={} rectificationId={} anulaciones={}",
                    lockedEvaluation.getId(), rectificationId, vigentes.size());
        }
        return vigentes.size();
    }
}

package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.ManualCorrectionDeadline;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * HU82: pasa a {@code EXPIRED} las entregas cuyo plazo de correccion manual ya vencio.
 *
 * <p>No es lo que impide corregir tarde: eso lo hace {@link ManualGradingService} con el
 * vencimiento guardado, y la cola ya no muestra lo vencido. El barrido pone al dia el estado
 * guardado, para que el alumno vea {@code CORRECTION_EXPIRED} y el motor reciba 404 al
 * consultar la nota (pedido 3 al G09).</p>
 *
 * <p>HU96: antes de vencer una entrega se le da la ultima oportunidad al {@link CorrectionHandoffFinalizer}.</p>
 *
 * <p>Cada evaluacion se vence en su transaccion y con su bloqueo, el mismo que toma el
 * profesor al corregir: una que falla no frena al resto del lote, y una que el profesor
 * termino de corregir mientras tanto no se vence.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CorrectionExpirationSweep {

    /** Donde se buscan y bloquean las evaluaciones. */
    private final EvaluationRepository evaluations;

    /** Una transaccion por evaluacion. */
    private final TransactionTemplate transactions;

    /** El instante del barrido. */
    private final Clock clock;

    /** El tamano del lote. */
    private final ManualCorrectionDeadline deadline;

    /** HU96: antes de vencer, asienta las sugerencias de la IA si la entrega lo admite. */
    private final CorrectionHandoffFinalizer finalizer;

    /** The organizations whose persisted work is swept separately. */
    private final TenantJobOrganizations organizations;

    /**
     * Vence un lote de lo que ya vencio. Lo que no entra en el lote queda para la proxima vuelta.
     *
     * @return cuantas evaluaciones paso a {@code EXPIRED}
     */
    public int expireDue() {
        final Instant now = clock.instant();
        int expired = 0;
        for (final UUID organizationId : organizations.findAll()) {
            for (final UUID id : evaluations.findDueCorrections(organizationId, now,
                    PageRequest.of(0, deadline.sweepBatchSize()))) {
                try {
                    if (Boolean.TRUE.equals(transactions.execute(status -> expire(id, now)))) {
                        expired++;
                    }
                } catch (RuntimeException ex) {
                    log.error("[HU82] No se pudo vencer la correccion, queda para la proxima vuelta | evaluationId={}",
                            id, ex);
                }
            }
        }
        if (expired > 0) {
            log.info("[HU82] Correcciones vencidas | cantidad={}", expired);
        }
        return expired;
    }

    // Con el bloqueo tomado se vuelve a mirar: el profesor pudo terminar de corregir entre la
    // busqueda y el bloqueo.
    private boolean expire(final UUID id, final Instant now) {
        final EvaluationEntity evaluation = evaluations.lockById(id).orElse(null);
        if (evaluation == null || !EvaluationStatus.PENDING.equals(evaluation.getStatus())
                || evaluation.getCorrectionDueAt() == null || now.isBefore(evaluation.getCorrectionDueAt())) {
            return false;
        }
        // HU96 (revision de Codex de la implementacion, R1): con el mismo bloqueo, primero se intenta asentar
        // las sugerencias de la IA. Una entrega que quedo fuera del lote del finalizador no se vence sin
        // haberse mirado, y si el asiento falla, la excepcion deshace la vuelta y no se vence.
        if (finalizer.tryFinalize(evaluation, now)) {
            log.info("[HU96] Se publico con las sugerencias de la IA en lugar de vencer | evaluationId={}", id);
            return false;
        }
        evaluation.setStatus(EvaluationStatus.EXPIRED);
        log.info("[HU82] Vencio la correccion manual | evaluationId={} vencimiento={}", id,
                evaluation.getCorrectionDueAt());
        return true;
    }
}

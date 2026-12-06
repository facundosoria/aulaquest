package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.models.EvaluationStatus;

import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradeRectificationEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.events.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.GradeRectifiedPayload;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.events.PlatformEventProperties;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Escribe {@code CHALLENGE_CORRECTED} en la tabla outbox (HU32-CA7): la nota final
 * de un intento, con la misma forma que la publica el G05.
 *
 * <p>Solo escribe: no publica ni llama a nadie. Tiene que correr dentro de la
 * transaccion del cierre, para que si esta falla no quede ni la evaluacion ni el
 * evento. {@code OutboxEventPublisher} lo manda despues a Kafka.</p>
 *
 * <p>No lleva aprobado: el umbral lo conoce el motor, que recibe la nota y decide.
 * Tampoco lleva {@code alumnoId} (CI-75) ni la clave o las respuestas. La nota va de
 * 0 a 100 porque los puntajes de un contenido suman 100 (CI-69), y viaja en decimal.</p>
 *
 * <p>El {@code attemptId} es la {@code deliveryId} del cierre: el id del intento que
 * nos manda el motor.</p>
 */
@Component
@RequiredArgsConstructor
public class CorrectionEventWriter {

    /** El tipo del agregado que cambio. */
    public static final String AGGREGATE_TYPE = "EVALUATION";

    /** La correccion termino y hay nota. */
    static final String STATUS_COMPLETED = "COMPLETED";

    /** Donde se escribe el evento. */
    private final OutboxEventWriter outbox;

    /** El nombre del tipo de evento. */
    private final PlatformEventProperties properties;

    /** HU112: the organization of each evaluation comes from its content. */
    private final ContentRepository contents;

    /**
     * Escribe el evento de una evaluacion ya corregida y guardada.
     *
     * @param evaluation la evaluacion, con id, nota y fecha de cierre
     * @return la fila escrita
     */
    public OutboxEventEntity write(final EvaluationEntity evaluation) {
        if (evaluation.getGrade() == null || EvaluationStatus.PENDING.equals(evaluation.getStatus())) {
            throw new IllegalStateException("HU33: no se publica una correccion pendiente o sin nota");
        }
        final String attemptId = evaluation.getDeliveryId().toString();
        return outbox.write(new OutboxEventWriter.PendingEvent(
                organizationOf(evaluation),
                properties.getChallengeCorrectedEventType(),
                AGGREGATE_TYPE,
                evaluation.getId().toString(),
                attemptId,
                new ChallengeCorrectedPayload(attemptId, evaluation.getGrade(), STATUS_COMPLETED),
                evaluation.getClosedAt()));
    }

    /**
     * HU54: escribe {@code CHALLENGE_GRADE_RECTIFIED} de una nota ya informada que cambio (contrato
     * G04-Motor v0.4, §5.2). Va con la misma clave que la primera nota, asi el motor las recibe en
     * orden. Corre en la transaccion que guarda la nota y el asiento.
     *
     * @param evaluation    la evaluacion, con su nota y revision nuevas
     * @param rectification el asiento recien guardado
     * @return la fila escrita
     */
    public OutboxEventEntity writeGradeRectified(final EvaluationEntity evaluation,
                                                 final GradeRectificationEntity rectification) {
        final String attemptId = evaluation.getDeliveryId().toString();
        return outbox.write(new OutboxEventWriter.PendingEvent(
                organizationOf(evaluation),
                properties.getGradeRectifiedEventType(),
                AGGREGATE_TYPE,
                evaluation.getId().toString(),
                attemptId,
                new GradeRectifiedPayload(attemptId, rectification.getGradeRevision(), rectification.getPreviousGrade(),
                        rectification.getNewGrade(), rectification.getId().toString(), rectification.getReason(),
                        rectification.getActorId(), rectification.getRectifiedAt()),
                rectification.getRectifiedAt()));
    }

    /**
     * Escribe {@code ATTEMPT_FINALIZED} de un intento recien congelado (HU65 CA4).
     *
     * <p>Va antes que la nota: su instante es el del cierre menos un microsegundo, asi el
     * publicador, que ordena por fecha, nunca manda la nota antes que el congelado. Ese instante
     * es solo de orden: el de la entrega va en {@code submittedAt} del payload.</p>
     *
     * @param evaluation la evaluacion ya guardada, con id y fecha de cierre
     * @return la fila escrita
     */
    public OutboxEventEntity writeAttemptFinalized(final EvaluationEntity evaluation) {
        final String attemptId = evaluation.getDeliveryId().toString();
        return outbox.write(new OutboxEventWriter.PendingEvent(
                organizationOf(evaluation),
                properties.getAttemptFinalizedEventType(),
                AGGREGATE_TYPE,
                evaluation.getId().toString(),
                attemptId,
                new AttemptFinalizedPayload(attemptId, evaluation.getClosedAt()),
                evaluation.getClosedAt().minus(1, ChronoUnit.MICROS)));
    }

    /**
     * HU112 - The organization of the evaluation, inherited from its content. It is read from the
     * persisted row because these events are also written by schedulers, which have no request.
     *
     * @param evaluation the evaluation
     * @return its organization
     * @throws IllegalStateException if the content is missing, which the FK makes impossible
     */
    private UUID organizationOf(final EvaluationEntity evaluation) {
        return contents.findOrganizationIdById(evaluation.getContentId())
                .orElseThrow(() -> new IllegalStateException("HU112: evaluation " + evaluation.getId()
                        + " has no content"));
    }
}

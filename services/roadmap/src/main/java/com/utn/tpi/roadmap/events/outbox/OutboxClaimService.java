package com.utn.tpi.roadmap.events.outbox;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Transacciones cortas de la entrega en dos fases del outbox.
 * Reclama el lote y lo marca PROCESSING en una transacción; el poller publica
 * fuera de toda transacción; y cada resultado se persiste en su propia transacción.
 * Así ningún lock de fila espera el ack de Kafka.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class OutboxClaimService {

    /** Repositorio de eventos outbox. */
    private final OutboxEventRepository outboxEventRepository;

    /** Propiedades de reintentos del outbox. */
    private final OutboxProperties properties;

    /** Propiedades del reclamo y de la DLT. */
    private final OutboxDeliveryProperties deliveryProperties;

    /** Plantilla de transacciones cortas. */
    private final TransactionTemplate transactionTemplate;

    /**
     * Constructor con inyección de dependencias.
     *
     * @param repository repositorio de eventos outbox
     * @param outboxProperties propiedades de reintentos
     * @param delivery outbox propiedades del reclamo y de la DLT
     * @param transactionManager administrador de transacciones
     */
    public OutboxClaimService(
            OutboxEventRepository repository,
            OutboxProperties outboxProperties,
            OutboxDeliveryProperties delivery,
            PlatformTransactionManager transactionManager
    ) {
        this.outboxEventRepository = repository;
        this.properties = outboxProperties;
        this.deliveryProperties = delivery;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Reclama hasta el tamaño configurado de eventos elegibles y los marca PROCESSING
     * con un lock que vence dentro de {@code app.outbox.lock-duration}.
     *
     * @param organizationId organización cuyos eventos se reclaman
     * @return lote reclamado, vacío si no hay eventos elegibles
     */
    public List<OutboxEventEntity> claimBatch(UUID organizationId) {
        List<OutboxEventEntity> claimed = transactionTemplate.execute(status -> {
            List<OutboxEventEntity> batch = outboxEventRepository.lockClaimableBatch(
                    resolveClaimBatchSize(), organizationId);
            Instant lockedUntil = Instant.now().plus(deliveryProperties.lockDuration());
            for (OutboxEventEntity event : batch) {
                event.markProcessing(lockedUntil, deliveryProperties.instanceId());
            }
            return batch;
        });
        return claimed != null ? claimed : List.of();
    }

    /**
     * Claims rows for the organization bound to the current execution.
     * @return claimed batch of events
     */
    public List<OutboxEventEntity> claimBatch() {
        return claimBatch(OrganizationContext.requireCurrent());
    }

    /**
     * Marca PUBLISHED el evento reclamado, limpiando lock y backoff.
     *
     * @param eventId identificador del evento
     * @param topic topic en el que se confirmó la publicación
     * @return true si el evento seguía PROCESSING y se marcó publicado
     */
    public boolean markPublished(UUID eventId, String topic) {
        Boolean updated = transactionTemplate.execute(status -> outboxEventRepository.findById(eventId)
                .filter(event -> isOwnedByThisInstance(event))
                .map(event -> {
                    event.markPublished(topic, Instant.now());
                    return true;
                })
                .orElse(false));
        return Boolean.TRUE.equals(updated);
    }

    /**
     * Registra el fallo de publicación y decide si el evento es reintentable o terminal.
     * Un fallo terminal queda FAILED y sin lock, retenido para redrive manual.
     *
     * @param eventId identificador del evento
     * @param error mensaje descriptivo del error
     * @return resultado del marcado; {@link DeliveryResult#skipped()} si el evento ya no está PROCESSING
     */
    public DeliveryResult markFailed(UUID eventId, String error) {
        DeliveryResult result = transactionTemplate.execute(status -> outboxEventRepository.findById(eventId)
                .filter(event -> isOwnedByThisInstance(event))
                .map(event -> {
                    event.markFailedAttempt(error, properties.maxAttempts());
                    event.scheduleNextAttempt(Instant.now(), properties.backoffBase(), properties.backoffMax());
                    return new DeliveryResult(true, event.getStatus() == OutboxStatus.FAILED,
                            event.getAttempts());
                })
                .orElse(DeliveryResult.skipped()));
        return result != null ? result : DeliveryResult.skipped();
    }

    /**
     * Resetea un evento FAILED a PENDING, limpia lock, error y backoff, y reinicia attempts.
     *
     * @param eventId identificador de contrato del evento
     * @return cantidad de filas actualizadas (0 si no existe o no está FAILED)
     */
    public int redrive(UUID eventId) {
        Integer updated = transactionTemplate.execute(status ->
                outboxEventRepository.resetFailedByEventId(eventId, OrganizationContext.requireCurrent(),
                        OutboxStatus.PENDING, OutboxStatus.FAILED));
        return updated != null ? updated : 0;
    }

    /**
     * Resetea todos los eventos FAILED a PENDING para reintentarlos en lote.
     *
     * @return cantidad de eventos redirigidos
     */
    public int redriveAllFailed() {
        Integer updated = transactionTemplate.execute(status ->
                outboxEventRepository.resetAllFailed(OrganizationContext.requireCurrent(),
                        OutboxStatus.PENDING, OutboxStatus.FAILED));
        return updated != null ? updated : 0;
    }

    private boolean isOwnedByThisInstance(OutboxEventEntity event) {
        return event.getStatus() == OutboxStatus.PROCESSING
                && deliveryProperties.instanceId().equals(event.getLockedBy());
    }

    private int resolveClaimBatchSize() {
        return deliveryProperties.claimBatchSize() > 0
                ? deliveryProperties.claimBatchSize()
                : properties.batchSize();
    }

    /**
     * Resultado de registrar un fallo de publicación.
     *
     * @param updated true si el evento seguía reclamado y se actualizó
     * @param terminal true si agotó los intentos y quedó FAILED
     * @param attempts intentos acumulados tras el fallo
     */
    public record DeliveryResult(boolean updated, boolean terminal, int attempts) {

        /**
         * Resultado para un evento que ya no pertenece a esta instancia.
         *
         * @return resultado sin cambios
         */
        public static DeliveryResult skipped() {
            return new DeliveryResult(false, false, 0);
        }
    }
}

package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Vacia el outbox hacia Kafka: manda las filas {@code PENDING} de la mas vieja a la
 * mas nueva y las marca {@code PUBLISHED}.
 *
 * <p>Si una fila falla, las siguientes del mismo intento esperan a la proxima vuelta: publicarlas
 * antes mandaria un evento por delante del anterior (por ejemplo la nota antes que la entrega).
 * Las de otros intentos siguen. Contrato G04-Motor v0.5, §5.1: todos los tipos se reintentan
 * sin limite, con backoff de 5 segundos a 5 minutos. {@code app.events.publisher.max-attempts}
 * es solo el umbral de alerta: desde ahi cada fallo registra ERROR y la metrica {@value #FAILED_METRIC}.</p>
 *
 * <p>La entrega es al menos una vez: si el broker acusa pero la marca no llega a
 * guardarse, la fila se vuelve a mandar. El {@code eventId} del sobre es el que permite
 * al consumidor descartar el repetido, como pide el contrato de la plataforma.</p>
 *
 * <p>Solo existe con {@code app.events.publisher.enabled=true}: sin broker (local, tests)
 * las filas se escriben igual y quedan pendientes.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.events.publisher.enabled", havingValue = "true")
public class OutboxEventPublisher {

    /** Metrica de fallos desde el umbral de alerta; el evento sigue pendiente. */
    static final String FAILED_METRIC = "outbox.events.failed";

    /** HU112: the Kafka header with the organization of the event, the same name as the envelope field. */
    public static final String ORGANIZATION_HEADER = "organization_id";

    /** De donde se leen y donde se marcan las filas. */
    private final OutboxEventRepository outbox;

    /** El productor de Kafka, con clave y valor como texto. */
    private final KafkaTemplate<String, String> kafka;

    /** Tamano de la vuelta, intentos y espera del acuse. */
    private final PlatformEventProperties properties;

    /** El reloj de la aplicacion, en UTC. */
    private final Clock clock;

    /** Para alertar sobre fallos persistentes sin abandonar el evento. */
    private final MeterRegistry registry;

    /**
     * Manda las filas pendientes, en orden. Si una falla, las siguientes del mismo intento
     * (misma clave) quedan para la proxima vuelta, para que no la sobrepasen; las de otros
     * intentos siguen, asi una fila que el broker rechaza no frena a todo el outbox (issue #68).
     */
    @Scheduled(fixedDelayString = "${app.events.publisher.fixed-delay:PT5S}")
    @Transactional
    public void publishPending() {
        final PageRequest page = PageRequest.of(0, properties.getPublisher().getBatchSize());
        for (final UUID organizationId : outbox.findDistinctOrganizationIds()) {
            if (!publishPendingOf(organizationId, page)) {
                return;
            }
        }
    }

    /**
     * Manda las filas listas de una organizacion; una clave que falla frena solo a las filas de esa clave.
     *
     * @param organizationId la organizacion dueña de las filas
     * @param page el lote
     * @return {@code false} si el hilo se interrumpio y hay que cortar el barrido
     */
    private boolean publishPendingOf(final UUID organizationId, final PageRequest page) {
        final Instant now = clock.instant();
        final List<OutboxEventEntity> pending = outbox.findReadyToPublish(organizationId,
                OutboxEventEntity.STATUS_PENDING, now, page);
        final Set<String> blockedKeys = new HashSet<>();
        for (final OutboxEventEntity event : pending) {
            if (blockedKeys.contains(event.getKafkaKey())) {
                continue;
            }
            // INT-04: la seleccion pudo esperar a otro publicador y no ver el backoff que este le fijo a la anterior.
            if (outbox.existsWaitingPredecessor(organizationId, OutboxEventEntity.STATUS_PENDING,
                    event.getKafkaKey(), event.getCreatedAt(), now)) {
                blockedKeys.add(event.getKafkaKey());
                continue;
            }
            if (!publish(event)) {
                if (Thread.currentThread().isInterrupted()) {
                    return false;
                }
                blockedKeys.add(event.getKafkaKey());
            }
        }
        return true;
    }

    /**
     * Manda una fila y guarda como quedo.
     *
     * @param event la fila pendiente
     * @return {@code true} si el broker la acuso
     */
    private boolean publish(final OutboxEventEntity event) {
        final PlatformEventProperties.Publisher config = properties.getPublisher();
        boolean sent = false;
        try {
            kafka.send(recordOf(event)).get(config.getSendTimeoutSeconds(), TimeUnit.SECONDS);
            event.markPublished(clock.instant());
            sent = true;
        } catch (ExecutionException | TimeoutException | RuntimeException failure) {
            event.registerFailedAttempt(clock.instant());
            log.warn("No se pudo publicar {} {} (intento {}): {}", event.getEventType(), event.getEventId(),
                    event.getAttempts(), failure.getMessage());
            if (event.getAttempts() >= config.getMaxAttempts()) {
                log.error("Evento pendiente tras {} intentos; se seguira reintentando | type={} eventId={} key={}",
                        event.getAttempts(), event.getEventType(), event.getEventId(), event.getKafkaKey());
                registry.counter(FAILED_METRIC, "eventType", event.getEventType()).increment();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        outbox.save(event);
        return sent;
    }

    /**
     * HU112 - The Kafka record of a row: the envelope as value and the organization of the aggregate also as the
     * {@value #ORGANIZATION_HEADER} header, so a consumer can route or drop it without parsing the body. The value
     * of both comes from the persisted row, never from the scheduler's thread.
     *
     * @param event the pending row
     * @return the record to send
     */
    static ProducerRecord<String, String> recordOf(final OutboxEventEntity event) {
        final ProducerRecord<String, String> record = new ProducerRecord<>(event.getDestinationTopic(),
                event.getKafkaKey(), event.getPayload());
        record.headers().add(ORGANIZATION_HEADER, event.getOrganizationId().toString().getBytes(StandardCharsets.UTF_8));
        return record;
    }
}

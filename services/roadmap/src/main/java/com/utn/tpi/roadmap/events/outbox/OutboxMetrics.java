package com.utn.tpi.roadmap.events.outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Métricas de backlog, lock y DLT del Transactional Outbox.
 * Publica gauges de Micrometer con la cantidad de eventos PENDING, PROCESSING,
 * PROCESSING vencidos y FAILED, la edad del pendiente más antiguo y contadores
 * de publicaciones a la DLT. El refresco es periódico para no consultar la base
 * en cada scrape de Prometheus.
 */
@Component
@Slf4j
@SuppressWarnings("PMD.CommentSize")
public class OutboxMetrics {

    /** Nombre del gauge de eventos pendientes. */
    public static final String PENDING_GAUGE = "roadmap.outbox.pending.events";

    /** Nombre del gauge de eventos en proceso de publicación. */
    public static final String PROCESSING_GAUGE = "roadmap.outbox.processing.events";

    /** Nombre del gauge de eventos PROCESSING con lock vencido. */
    public static final String EXPIRED_PROCESSING_GAUGE = "roadmap.outbox.expired.processing.events";

    /** Nombre del gauge de eventos fallidos. */
    public static final String FAILED_GAUGE = "roadmap.outbox.failed.events";

    /** Nombre del gauge de edad del pendiente más antiguo, en segundos. */
    public static final String OLDEST_PENDING_AGE_GAUGE = "roadmap.outbox.oldest.pending.age.seconds";

    /** Nombre del contador de publicaciones exitosas a la DLT. */
    public static final String DLT_PUBLISHED_COUNTER = "roadmap.outbox.dlt.published";

    /** Nombre del contador de publicaciones fallidas a la DLT. */
    public static final String DLT_FAILED_COUNTER = "roadmap.outbox.dlt.failed";

    /** Global service metrics use JDBC so actuator and scheduler threads need no tenant session. */
    private final JdbcTemplate jdbc;

    /** Cantidad de eventos pendientes. */
    private final AtomicLong pending = new AtomicLong();

    /** Cantidad de eventos en proceso de publicación. */
    private final AtomicLong processing = new AtomicLong();

    /** Cantidad de eventos PROCESSING con lock vencido. */
    private final AtomicLong expiredProcessing = new AtomicLong();

    /** Cantidad de eventos fallidos. */
    private final AtomicLong failed = new AtomicLong();

    /** Contador de eventos publicados en la DLT. */
    private final Counter dltPublished;

    /** Contador de intentos fallidos de publicar en la DLT. */
    private final Counter dltFailed;

    /** Edad en segundos del evento pendiente más antiguo. */
    private final AtomicLong oldestPendingAgeSeconds = new AtomicLong();

    /**
     * Constructor con inyección de dependencias y registro de gauges.
     *
     * @param outboxJdbc acceso global de solo lectura al outbox
     * @param registry registro de métricas de Micrometer
     */
    public OutboxMetrics(JdbcTemplate outboxJdbc, MeterRegistry registry) {
        this.jdbc = outboxJdbc;
        Gauge.builder(PENDING_GAUGE, pending, AtomicLong::doubleValue)
                .description("Eventos outbox en estado PENDING")
                .register(registry);
        Gauge.builder(PROCESSING_GAUGE, processing, AtomicLong::doubleValue)
                .description("Eventos outbox en estado PROCESSING")
                .register(registry);
        Gauge.builder(EXPIRED_PROCESSING_GAUGE, expiredProcessing, AtomicLong::doubleValue)
                .description("Eventos outbox PROCESSING con lock vencido")
                .register(registry);
        Gauge.builder(FAILED_GAUGE, failed, AtomicLong::doubleValue)
                .description("Eventos outbox en estado FAILED")
                .register(registry);
        Gauge.builder(OLDEST_PENDING_AGE_GAUGE, oldestPendingAgeSeconds, AtomicLong::doubleValue)
                .description("Edad en segundos del evento outbox pendiente más antiguo")
                .register(registry);
        this.dltPublished = Counter.builder(DLT_PUBLISHED_COUNTER)
                .description("Eventos outbox agotados publicados en la DLT")
                .register(registry);
        this.dltFailed = Counter.builder(DLT_FAILED_COUNTER)
                .description("Publicaciones fallidas a la DLT del outbox")
                .register(registry);
    }

    /**
     * Toma una foto live del outbox desde la base.
     *
     * @return cantidades y edad del pendiente más antiguo
     */
    public OutboxSnapshot capture() {
        Instant now = Instant.now();
        return jdbc.queryForObject("SELECT COUNT(CASE WHEN status = 'PENDING' THEN 1 END) AS pending, "
                        + "COUNT(CASE WHEN status = 'PROCESSING' THEN 1 END) AS processing, "
                        + "COUNT(CASE WHEN status = 'PROCESSING' AND (locked_until IS NULL OR locked_until <= ?) "
                        + "THEN 1 END) AS expired, COUNT(CASE WHEN status = 'FAILED' THEN 1 END) AS failed, "
                        + "MIN(CASE WHEN status = 'PENDING' THEN created_at END) AS oldest "
                        + "FROM outbox_event WHERE deleted_at IS NULL",
                (row, index) -> {
                    Timestamp oldest = row.getTimestamp("oldest");
                    Duration age = oldest == null ? Duration.ZERO : Duration.between(oldest.toInstant(), now);
                    return new OutboxSnapshot(row.getLong("pending"), row.getLong("processing"),
                            row.getLong("expired"), row.getLong("failed"), age.isNegative() ? Duration.ZERO : age);
                }, Timestamp.from(now));
    }

    /**
     * Refresca los gauges publicados a partir de una lectura de la base.
     */
    @Scheduled(fixedDelayString = "${app.outbox.metrics-interval-ms:15000}",
            initialDelayString = "${app.outbox.metrics-initial-delay-ms:5000}")
    public void refresh() {
        try {
            OutboxSnapshot snapshot = capture();
            pending.set(snapshot.pending());
            processing.set(snapshot.processing());
            expiredProcessing.set(snapshot.expiredProcessing());
            failed.set(snapshot.failed());
            oldestPendingAgeSeconds.set(snapshot.oldestPendingAge().toSeconds());
        } catch (RuntimeException e) {
            log.debug("No se pudieron actualizar las métricas del outbox: {}", e.getMessage());
        }
    }

    /**
     * Registra una publicación exitosa del payload original en la DLT.
     */
    public void recordDltPublished() {
        dltPublished.increment();
    }

    /**
     * Registra un intento fallido de publicar el payload original en la DLT.
     */
    public void recordDltFailure() {
        dltFailed.increment();
    }

    /**
     * Foto inmutable del estado del outbox.
     *
     * @param pending cantidad de eventos PENDING
     * @param processing cantidad de eventos PROCESSING
     * @param expiredProcessing cantidad de eventos PROCESSING con lock vencido
     * @param failed cantidad de eventos FAILED
     * @param oldestPendingAge edad del evento PENDING más antiguo
     */
    public record OutboxSnapshot(long pending, long processing, long expiredProcessing,
                                 long failed, Duration oldestPendingAge) {
    }
}

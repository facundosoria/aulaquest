package ar.edu.utn.frc.tup.p4.llm.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Hace visible el backlog de eventos ATTEMPT_CLOSED retenidos como HELD: publica un gauge por
 * motivo y emite un único WARN periódico cuando las filas llevan más de 24 horas esperando.
 * La retención sigue siendo responsabilidad de la política; acá solo se la observa.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class LlmOutboxHeldMonitor {

    /** Nombre del gauge de eventos HELD, etiquetado por motivo. */
    public static final String HELD_GAUGE = "llm_outbox_held";
    /** Motivo informado cuando la fila no tiene last_error. */
    public static final String UNKNOWN_REASON = "UNKNOWN";
    /** Etiqueta del motivo de retención. */
    private static final String REASON_TAG = "reason";
    /** Horas tras las cuales un evento HELD se considera viejo. */
    private static final int STALE_HOURS = 24;
    /** Horas mínimas entre dos WARN del mismo backlog. */
    private static final int WARN_INTERVAL_HOURS = 1;
    /** Antigüedad que dispara el WARN. */
    private static final Duration STALE_AFTER = Duration.ofHours(STALE_HOURS);
    /** Ventana mínima entre WARN periódicos. */
    private static final Duration WARN_INTERVAL = Duration.ofHours(WARN_INTERVAL_HOURS);

    /** Eventos durables del outbox. */
    private final LlmOutboxRepository repository;
    /** Registry opcional; los scrapes leen memoria, nunca la base. */
    private final ObjectProvider<MeterRegistry> meterRegistry;
    /** Reloj del corte de antigüedad y del throttling del aviso. */
    private final Clock clock;
    /** Valor informativo de LLM_NOT_EVALUATED_READY. */
    private final boolean notEvaluatedReady;
    /** Última muestra leída, compartida por todos los gauges. */
    private final AtomicReference<Map<String, Long>> currentSample = new AtomicReference<>(Map.of());
    /** Motivos que ya tienen un gauge registrado. */
    private final Set<String> registeredReasons = ConcurrentHashMap.newKeySet();
    /** Instante del último WARN emitido. */
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>();

    /**
     * Crea el monitor.
     * @param outboxRepository eventos durables
     * @param registry registry opcional de Micrometer
     * @param timeSource reloj del corte de antigüedad
     * @param ready valor de LLM_NOT_EVALUATED_READY
     */
    public LlmOutboxHeldMonitor(LlmOutboxRepository outboxRepository,
            ObjectProvider<MeterRegistry> registry, Clock timeSource,
            @Value("${app.llm.evaluation-delivery.not-evaluated-ready:false}") boolean ready) {
        this.repository = outboxRepository;
        this.meterRegistry = registry;
        this.clock = timeSource;
        this.notEvaluatedReady = ready;
    }

    /**
     * Refresca los gauges y, si hay HELD viejos, emite un único WARN por ventana.
     * Reutiliza el scheduler compartido de la aplicación: no crea un scheduler nuevo.
     */
    @Scheduled(fixedDelayString = "${app.llm.outbox-monitor.interval:5m}",
            initialDelayString = "${app.llm.outbox-monitor.initial-delay:10s}")
    public void refresh() {
        Map<String, Long> held = counts(repository.countByStatusGroupedByLastError(LlmOutboxStatus.HELD));
        currentSample.set(held);
        publishGauges(held);
        warnAboutStale();
    }

    /**
     * Registra un gauge por motivo la primera vez que aparece; un scrape lee la muestra en memoria.
     * @param held conteos actuales por motivo
     */
    private void publishGauges(Map<String, Long> held) {
        MeterRegistry meters = meterRegistry.getIfAvailable();
        if (meters == null) {
            return;
        }
        for (String reason : held.keySet()) {
            if (registeredReasons.add(reason)) {
                Gauge.builder(HELD_GAUGE, currentSample,
                        sample -> sample.get().getOrDefault(reason, 0L).doubleValue())
                        .tag(REASON_TAG, reason)
                        .register(meters);
            }
        }
    }

    /** Avisa una sola vez por ventana cuando quedaron HELD con más de 24 horas. */
    private void warnAboutStale() {
        Instant now = clock.instant();
        Instant cutoff = now.minus(STALE_AFTER);
        Map<String, Long> stale = counts(repository.countByStatusCreatedBeforeGroupedByLastError(
                LlmOutboxStatus.HELD, cutoff));
        if (stale.isEmpty() || !reserveWarning(now)) {
            return;
        }
        log.warn("HELD ATTEMPT_CLOSED events older than {}h by reason: {} (LLM_NOT_EVALUATED_READY={})",
                STALE_AFTER.toHours(), stale, notEvaluatedReady);
    }

    /**
     * Reserva la ventana de aviso de forma atómica para no repetir el WARN en cada pasada.
     * @param now instante de la pasada actual
     * @return true cuando la ventana quedó reservada
     */
    private boolean reserveWarning(Instant now) {
        Instant previous = lastWarning.get();
        if (previous != null && Duration.between(previous, now).compareTo(WARN_INTERVAL) < 0) {
            return false;
        }
        return lastWarning.compareAndSet(previous, now);
    }

    /**
     * Normaliza las filas del repositorio en un mapa ordenado motivo -> total.
     * @param rows filas devueltas por el repositorio
     * @return conteos por motivo
     */
    private static Map<String, Long> counts(List<Object[]> rows) {
        Map<String, Long> result = new LinkedHashMap<>();
        if (rows == null) {
            return result;
        }
        for (Object[] row : rows) {
            String reason = row[0] == null ? UNKNOWN_REASON : row[0].toString();
            long total = row[1] instanceof Number number ? number.longValue() : 0L;
            result.merge(reason, total, Long::sum);
        }
        return result;
    }
}

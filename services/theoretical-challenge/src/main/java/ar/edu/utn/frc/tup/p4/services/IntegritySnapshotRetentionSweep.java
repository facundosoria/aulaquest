package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.configs.IntegritySnapshotRetentionSettings;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTelemetryEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * HU118: vacia las fotos del texto ({@code ANSWER_SNAPSHOT}) de los intentos cuya integridad ya se resolvio.
 *
 * <p>Las fotos guardan el texto completo de cada respuesta y solo sirven para que el profe reproduzca una
 * respuesta sospechosa (HU115). Un intento se vacia cuando esta cerrado, no tiene alertas {@code OPEN} ni
 * {@code CONTACTED} y paso el margen desde lo ultimo que paso: el cierre o la ultima resolucion de HU116.
 * Los demas eventos no guardan texto del alumno y se conservan, porque explican cada alerta.</p>
 *
 * <p>Vaciar no es borrar (HU20): la fila queda con su {@code seq}, que sostiene la idempotencia de la ingesta
 * de HU113. La eleccion de los intentos y el vaciado van en un solo {@code UPDATE}, asi una alerta que cambia
 * de estado en el medio no deja una foto vaciada por error.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegritySnapshotRetentionSweep {

    /** Donde estan las fotos. */
    private final AttemptTelemetryEventRepository telemetry;

    /** El instante del barrido. */
    private final Clock clock;

    /** El margen y el tamano del lote. */
    private final IntegritySnapshotRetentionSettings settings;

    /** The organizations whose persisted work is swept separately. */
    private final TenantJobOrganizations organizations;

    /**
     * Vacia las fotos de un lote de intentos con el margen vencido. Correrlo de nuevo sobre el mismo intento no
     * escribe nada: sus fotos ya tienen {@code deleted_at} y el intento deja de elegirse.
     *
     * @return cuantas fotos vacio
     */
    @Transactional
    public int purgeExpired() {
        final Instant now = clock.instant();
        final Instant cutoff = now.minus(Duration.ofDays(settings.integritySnapshotDays()));
        int purged = 0;
        for (final UUID organizationId : organizations.findAll()) {
            purged += telemetry.purgeResolvedSnapshots(organizationId, cutoff, now,
                    settings.integritySnapshotBatchSize());
        }
        if (purged > 0) {
            log.info("[HU118] Fotos del texto vaciadas por retencion | fotos={}", purged);
        }
        return purged;
    }
}

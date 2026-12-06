package ar.edu.utn.frc.tup.p4.services;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * HU118: corre el barrido de retencion de las fotos del texto cada
 * {@code app.retention.integrity-snapshot-sweep.delay}. Apagado en los tests, que lo llaman a mano.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.retention.integrity-snapshot-sweep.enabled", havingValue = "true")
public class IntegritySnapshotRetentionScheduler {

    /** El barrido. */
    private final IntegritySnapshotRetentionSweep sweep;

    /**
     * Una vuelta del barrido.
     */
    @Scheduled(fixedDelayString = "${app.retention.integrity-snapshot-sweep.delay}")
    public void run() {
        sweep.purgeExpired();
    }
}

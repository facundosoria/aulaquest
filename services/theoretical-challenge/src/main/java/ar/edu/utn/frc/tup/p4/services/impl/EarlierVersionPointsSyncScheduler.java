package ar.edu.utn.frc.tup.p4.services.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** QA H-01: aplica las ponderaciones pendientes con su propio interruptor. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.points-sync.enabled", havingValue = "true", matchIfMissing = true)
public class EarlierVersionPointsSyncScheduler {

    /** Barrido transaccional por organizacion. */
    private final EarlierVersionPointsSync sync;

    /** Aplica las pendientes cuyas versiones ya no tienen intentos abiertos. */
    @Scheduled(fixedDelayString = "${app.points-sync.delay:PT1M}")
    public void run() {
        sync.runBatch();
    }
}

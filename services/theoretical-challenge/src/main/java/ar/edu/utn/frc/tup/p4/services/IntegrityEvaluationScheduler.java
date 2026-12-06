package ar.edu.utn.frc.tup.p4.services;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** ITG-03: procesa el trabajo durable con su propio interruptor. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.integrity.evaluation.enabled", havingValue = "true")
public class IntegrityEvaluationScheduler {
    /** Barrido transaccional por organizacion. */
    private final IntegrityEvaluationJobs jobs;

    /** Reintenta los pendientes sin intervenir en el cierre de entregas. */
    @Scheduled(fixedDelayString = "${app.integrity.evaluation.delay}")
    public void run() {
        jobs.runBatch();
    }
}

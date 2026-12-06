package ar.edu.utn.frc.tup.p4.services;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * HU102: corre el barrido de intentos SUBMIT vencidos cada {@code app.attempts.time-limit-sweep.delay}.
 * Apagado en los tests, que lo llaman a mano con el reloj que mueven ellos.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.attempts.time-limit-sweep.enabled", havingValue = "true")
public class TimeLimitSubmitScheduler {

    /** El barrido. */
    private final TimeLimitSubmitSweep sweep;

    /**
     * Una vuelta del barrido.
     */
    @Scheduled(fixedDelayString = "${app.attempts.time-limit-sweep.delay}")
    public void run() {
        sweep.closeOverdue();
    }
}

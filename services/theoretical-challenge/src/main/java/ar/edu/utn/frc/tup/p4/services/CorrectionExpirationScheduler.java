package ar.edu.utn.frc.tup.p4.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * HU82: corre el barrido de correcciones vencidas cada
 * {@code app.correction.manual-deadline.sweep-delay}. Apagado en los tests, que lo llaman a mano
 * con el reloj que mueven ellos.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.correction.manual-deadline.sweep-enabled", havingValue = "true")
public class CorrectionExpirationScheduler {

    /** El barrido. */
    private final CorrectionExpirationSweep sweep;

    /** HU96: preaviso, traspaso y cierre con las sugerencias de la IA. */
    private final CorrectionHandoffSweep handoff;

    /**
     * Una vuelta del barrido. La HU96 corre antes que el vencimiento de la HU82: lo que se puede publicar
     * con las sugerencias de la IA se publica antes de vencer.
     */
    @Scheduled(fixedDelayString = "${app.correction.manual-deadline.sweep-delay}")
    public void run() {
        try {
            handoff.run();
        } catch (RuntimeException ex) {
            // El vencimiento de la HU82 corre igual: cada evaluacion se mira antes en el finalizador.
            log.error("[HU96] Fallo la vuelta del traspaso a la IA", ex);
        }
        sweep.expireDue();
    }
}

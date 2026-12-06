package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * HU102: el respaldo de los intentos que el motor entrega solo al vencer ({@code on_time_limit = SUBMIT}).
 *
 * <p>Lo normal es cerrarlos al recibir {@code ATTEMPT_EXPIRED}, que el motor publica
 * {@code app.attempts.time-limit-grace-seconds} (30 s) despues del plazo. Si el evento no llega (el
 * barrido del motor entrega primero y lo cancela, o se pierde), el intento quedaria abierto para
 * siempre y el motor esperando la nota. El barrido cierra los que siguen sin entrega {@link #grace()}
 * despues del plazo, con la misma hora de entrega que el motor: el plazo de la apertura.</p>
 *
 * <p>Los valores se validan al arrancar, igual que {@link ManualCorrectionDeadline}.</p>
 *
 * @param grace     cuanto se espera al evento del motor despues del plazo antes de cerrar por la nuestra
 * @param batchSize cuantos intentos cierra el barrido como maximo por vuelta
 */
@ConfigurationProperties(prefix = "app.attempts.time-limit-sweep")
public record TimeLimitSubmitSweepSettings(Duration grace, int batchSize) {

    /**
     * Valida la espera y el lote.
     *
     * @param grace     espera al evento del motor
     * @param batchSize tope del barrido por vuelta
     * @throws IllegalArgumentException si alguno esta fuera de rango
     */
    public TimeLimitSubmitSweepSettings {
        if (grace == null || grace.isNegative()) {
            throw new IllegalArgumentException("app.attempts.time-limit-sweep.grace no puede ser negativo");
        }
        if (batchSize <= 0) {
            throw new IllegalArgumentException("app.attempts.time-limit-sweep.batch-size tiene que ser positivo");
        }
    }
}

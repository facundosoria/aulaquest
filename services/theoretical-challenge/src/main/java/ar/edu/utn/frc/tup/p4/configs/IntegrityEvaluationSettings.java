package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * ITG-03: limita el trabajo de cada vuelta, sin perder pendientes al reiniciar.
 * @param batchSize tareas por organizacion y vuelta
 * @param maxAttempts intentos de una tarea antes de dejarla para revision manual
 * @param retryBackoff espera tras el primer fallo; se duplica en cada fallo siguiente, hasta una hora
 */
@ConfigurationProperties(prefix = "app.integrity.evaluation")
public record IntegrityEvaluationSettings(int batchSize, @DefaultValue("10") int maxAttempts,
                                          @DefaultValue("PT1M") Duration retryBackoff) {
    /**
     * Valida el lote y los reintentos al arrancar.
     * @param batchSize cantidad positiva de tareas
     * @param maxAttempts cantidad positiva de intentos
     * @param retryBackoff espera no negativa
     */
    public IntegrityEvaluationSettings {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("app.integrity.evaluation.batch-size tiene que ser positivo");
        }
        if (maxAttempts <= 0) {
            throw new IllegalArgumentException("app.integrity.evaluation.max-attempts tiene que ser positivo");
        }
        if (retryBackoff == null || retryBackoff.isNegative()) {
            throw new IllegalArgumentException("app.integrity.evaluation.retry-backoff no puede ser negativo");
        }
    }
}

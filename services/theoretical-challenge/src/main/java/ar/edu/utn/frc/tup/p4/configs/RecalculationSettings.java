package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HU53: limita cada vuelta sin bloquear todas las evaluaciones.
 * @param batchSize maximo de trabajos por vuelta
 */
@ConfigurationProperties(prefix = "app.recalculation")
public record RecalculationSettings(int batchSize) {
    /**
     * Valida la configuracion al iniciar.
     * @param batchSize limite positivo
     */
    public RecalculationSettings {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("app.recalculation.batch-size debe ser positivo");
        }
    }
}


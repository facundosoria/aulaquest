package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Limite de respuestas para la rectificacion masiva.
 *
 * @param bulkMaxSize maximo de correction_ids por solicitud, por defecto 100
 */
@ConfigurationProperties(prefix = "app.correction")
public record BulkCorrectionSettings(int bulkMaxSize) {

    /** Tope predeterminado si no se especifica. */
    public static final int DEFAULT_MAX_SIZE = 100;

    /**
     * Valida que el tope sea positivo.
     *
     * @param bulkMaxSize tope positivo
     */
    public BulkCorrectionSettings {
        if (bulkMaxSize <= 0) {
            throw new IllegalArgumentException("app.correction.bulk-max-size debe ser positivo");
        }
    }
}

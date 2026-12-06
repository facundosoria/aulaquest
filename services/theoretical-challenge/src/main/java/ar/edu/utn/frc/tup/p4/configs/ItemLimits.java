package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * API-01: acotar el contenido antes de normalizar, asignar ids o crear una version.
 * @param maxStatementChars maximo del enunciado, en caracteres
 * @param maxJsonChars maximo conjunto de payload y criterion serializados, en caracteres
 */
@ConfigurationProperties(prefix = "app.items")
public record ItemLimits(int maxStatementChars, int maxJsonChars) {
    /**
     * @param maxStatementChars limite del enunciado
     * @param maxJsonChars limite total de JSON
     */
    public ItemLimits {
        if (maxStatementChars <= 0 || maxJsonChars <= 0) {
            throw new IllegalArgumentException("app.items.max-statement-chars y max-json-chars deben ser positivos");
        }
    }
}

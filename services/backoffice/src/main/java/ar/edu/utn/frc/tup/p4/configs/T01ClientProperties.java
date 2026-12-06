package ar.edu.utn.frc.tup.p4.configs;

import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parametros de integracion con el Gateway de plataforma (US-03 T2).
 * Se resuelven por variables de entorno: el repositorio no versiona
 * endpoints de despliegue ni secretos.
 */
@Data
@NoArgsConstructor
@ConfigurationProperties(prefix = "app.integration.gateway")
public class T01ClientProperties {

    /** Tiempo de conexion por defecto en milisegundos. */
    private static final long DEFAULT_CONNECT_TIMEOUT_MS = 3000L;

    /** Tiempo de lectura por defecto en milisegundos. */
    private static final long DEFAULT_READ_TIMEOUT_MS = 5000L;

    /** URL base del Gateway de plataforma. */
    private String baseUrl = "http://localhost:8080";

    /** Tiempo maximo de conexion en milisegundos. */
    private long connectTimeoutMs = DEFAULT_CONNECT_TIMEOUT_MS;

    /** Tiempo maximo de lectura en milisegundos. */
    private long readTimeoutMs = DEFAULT_READ_TIMEOUT_MS;
}

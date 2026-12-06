package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.springframework.boot.context.properties.ConfigurationProperties;
import java.net.URI;
import java.time.Duration;

/**
 * El cliente hacia el Motor ({@code engine-challenge-service}): direccion del gateway, tiempos limite, path del
 * contexto de autoria teorica y el token que pide.
 *
 * @param gatewayUrl     el gateway
 * @param connectTimeout tiempo limite para conectar
 * @param readTimeout    tiempo limite de lectura
 * @param authoringPath  path del contexto de autoria, con {@code {id}}
 * @param audience       audiencia del token de servicio
 * @param scope          scope del token de servicio
 */
@ConfigurationProperties(prefix = "app.clients.engine")
public record EngineClientProperties(URI gatewayUrl, Duration connectTimeout, Duration readTimeout,
                                     String authoringPath, String audience, String scope) {

    /** La variable del path que se reemplaza por el id del desafio. */
    public static final String ID_VARIABLE = "{id}";

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.engine.";

    /**
     * Valida la configuracion al arrancar.
     *
     * @param gatewayUrl     el gateway
     * @param connectTimeout tiempo limite para conectar
     * @param readTimeout    tiempo limite de lectura
     * @param authoringPath  path del contexto de autoria
     * @param audience       audiencia del token
     * @param scope          scope del token
     */
    public EngineClientProperties {
        CoursesClientProperties.requireHttpUrl(gatewayUrl, PREFIX + "gateway-url");
        CoursesClientProperties.requirePositive(connectTimeout, PREFIX + "connect-timeout");
        CoursesClientProperties.requirePositive(readTimeout, PREFIX + "read-timeout");
        if (authoringPath == null || !authoringPath.startsWith("/") || !authoringPath.contains(ID_VARIABLE)) {
            throw new IllegalArgumentException(PREFIX + "authoring-path tiene que empezar con / y contener "
                    + ID_VARIABLE);
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "audience es obligatorio");
        }
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "scope es obligatorio");
        }
    }

    /**
     * El destino y el scope del token de servicio.
     *
     * @return audiencia y scope
     */
    public ServiceTokenGrant grant() {
        return new ServiceTokenGrant(audience, scope);
    }
}

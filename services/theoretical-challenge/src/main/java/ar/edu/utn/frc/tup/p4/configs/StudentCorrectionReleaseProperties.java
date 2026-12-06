package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HU74 - La consulta de la liberacion de la correccion en el Motor: path y token. La direccion del gateway y los
 * tiempos limite son los del cliente del Motor ({@link EngineClientProperties}).
 *
 * @param path     path de la decision, con {@code {challengeId}} y {@code {attemptId}}
 * @param audience audiencia del token de servicio
 * @param scope    scope del token de servicio
 */
@ConfigurationProperties(prefix = "app.clients.engine.student-review-verdict")
public record StudentCorrectionReleaseProperties(String path, String audience, String scope) {

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.engine.student-review-verdict.";

    /**
     * Valida la configuracion al arrancar.
     *
     * @param path     path de la decision
     * @param audience audiencia del token
     * @param scope    scope del token
     */
    public StudentCorrectionReleaseProperties {
        if (path == null || !path.startsWith("/") || !path.contains("{challengeId}") || !path.contains("{attemptId}")) {
            throw new IllegalArgumentException(PREFIX + "path tiene que empezar con / y contener {challengeId} y "
                    + "{attemptId}");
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

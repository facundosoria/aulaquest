package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.models.ServiceTokenGrant;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * HU115: como se le pide a Usuarios (Tema 01, {@code users-service}) el nombre publico del alumno, a traves
 * del gateway.
 *
 * <p>El path, la audiencia y el scope son del contrato {@code users-service-http-contract} v2 de SkillHub:
 * {@code GET /api/users/profile/{id}} con un token de servicio que tenga {@code users.profile.read}, scope que
 * esta en el catalogo de Usuarios para la audiencia {@code users-service}. Se configuran y no se escriben en el
 * codigo, y se validan al arrancar: un valor invalido frena el servicio nombrando la propiedad.</p>
 *
 * <p>La consulta esta en el camino del profesor y la vista funciona sin el nombre (queda «Alumno no
 * disponible»), asi que los tiempos limite son cortos: esperar mas no mejora nada.</p>
 *
 * @param gatewayUrl     direccion del gateway; las llamadas salen por ahi, nunca al host de Usuarios
 * @param connectTimeout cuanto se espera para abrir la conexion
 * @param readTimeout    cuanto se espera la respuesta una vez conectado
 * @param profilePath    el path del perfil publico detras del gateway, con {@value #ID_VARIABLE}
 * @param audience       el servicio destino del token
 * @param scope          la operacion del token
 * @param byIdsPath      el path que resuelve los nombres de varias personas en un pedido
 * @param byIdsScope     la operacion del token de ese pedido; es otro token, uno por scope
 */
@ConfigurationProperties(prefix = "app.clients.users")
public record UsersClientProperties(URI gatewayUrl, Duration connectTimeout, Duration readTimeout,
                                    String profilePath, String audience, String scope, String byIdsPath,
                                    String byIdsScope) {

    /** La variable del path que se reemplaza por el id del alumno. */
    public static final String ID_VARIABLE = "{id}";

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.users.";

    /**
     * Valida la configuracion.
     *
     * @param gatewayUrl     direccion del gateway
     * @param connectTimeout tiempo limite para conectar
     * @param readTimeout    tiempo limite para leer la respuesta
     * @param profilePath    el path del perfil publico
     * @param audience       la audiencia del token
     * @param scope          el scope del token
     * @param byIdsPath      el path de los nombres por lote
     * @param byIdsScope     el scope del token de ese pedido
     * @throws IllegalArgumentException si falta un valor o un tiempo no es positivo
     */
    public UsersClientProperties {
        CoursesClientProperties.requireHttpUrl(gatewayUrl, PREFIX + "gateway-url");
        CoursesClientProperties.requirePositive(connectTimeout, PREFIX + "connect-timeout");
        CoursesClientProperties.requirePositive(readTimeout, PREFIX + "read-timeout");
        if (profilePath == null || !profilePath.startsWith("/") || !profilePath.contains(ID_VARIABLE)) {
            throw new IllegalArgumentException(PREFIX + "profile-path tiene que empezar con / y contener "
                    + ID_VARIABLE);
        }
        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "audience es obligatorio");
        }
        if (scope == null || scope.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "scope es obligatorio");
        }
        if (byIdsPath == null || !byIdsPath.startsWith("/")) {
            throw new IllegalArgumentException(PREFIX + "by-ids-path tiene que empezar con /");
        }
        if (byIdsScope == null || byIdsScope.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "by-ids-scope es obligatorio");
        }
    }

    /**
     * El token que hace falta para leer el perfil publico.
     *
     * @return la audiencia y el scope
     */
    public ServiceTokenGrant grant() {
        return new ServiceTokenGrant(audience, scope);
    }

    /**
     * El token que hace falta para pedir los nombres de varias personas juntas.
     *
     * @return la audiencia y el scope del pedido por lote
     */
    public ServiceTokenGrant byIdsGrant() {
        return new ServiceTokenGrant(audience, byIdsScope);
    }
}

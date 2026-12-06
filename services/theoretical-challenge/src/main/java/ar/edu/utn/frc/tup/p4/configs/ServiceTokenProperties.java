package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * Como pide el servicio su propio token {@code client_credentials} para llamar a otro micro (HU23).
 *
 * <p>El cliente de servicio lo dio de alta Identidad ({@code tpi-system-compose}, registro
 * {@code needs: [course.enrollment.read]}). El id y el secreto llegan por las variables estandar de la
 * plataforma, {@code APP_CLIENT_ID} y {@code APP_CLIENT_SECRET}: el secreto lo deja el agente de Vault
 * en el {@code app.env} del equipo y nunca se escribe en el repo ni en un log.</p>
 *
 * <p>Un secreto vacio no frena el arranque en {@code dev} y en los tests: no hay Vault y el
 * servicio tiene que levantar igual. Sin secreto no se pide el token y la consulta a Cursos responde 503
 * (nunca autoriza); el log lo dice al arrancar y en cada intento. En {@code prod},
 * {@link ProductionProperties} exige el secreto (issue #94).</p>
 *
 * <p><strong>Por que estos tiempos limite son cortos.</strong> Cuando el token guardado vencio, pedirlo
 * se suma a la consulta a Cursos dentro de la misma request, y las dos juntas tienen que quedar por
 * debajo del presupuesto de 3 s del camino del alumno ({@link CoursesClientProperties#requireRoomForToken}). El pedido
 * del token es una consulta corta dentro de la red; por eso se le da menos que a Cursos.</p>
 *
 * @param gatewayUrl     direccion del gateway: el token se pide por ahi, como cualquier llamada
 * @param clientId       el id del cliente de servicio, que es el id del servicio
 * @param clientSecret   el secreto del cliente de servicio; vacio (o null) si no hay Vault
 * @param connectTimeout cuanto se espera para abrir la conexion
 * @param readTimeout    cuanto se espera la respuesta una vez conectado
 * @param refreshMargin  cuanto antes de que venza se deja de usar un token guardado
 */
@ConfigurationProperties(prefix = "app.service-token")
public record ServiceTokenProperties(URI gatewayUrl, String clientId, String clientSecret,
                                     Duration connectTimeout, Duration readTimeout, Duration refreshMargin) {

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.service-token.";

    /**
     * Valida la configuracion.
     *
     * @param gatewayUrl     direccion del gateway
     * @param clientId       id del cliente de servicio
     * @param clientSecret   secreto del cliente de servicio
     * @param connectTimeout tiempo limite para conectar
     * @param readTimeout    tiempo limite para leer la respuesta
     * @param refreshMargin  anticipacion con la que se renueva el token
     * @throws IllegalArgumentException si falta un valor o un tiempo no es positivo
     */
    public ServiceTokenProperties {
        CoursesClientProperties.requireHttpUrl(gatewayUrl, PREFIX + "gateway-url");
        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException(PREFIX + "client-id es obligatorio: es el id del servicio (APP_CLIENT_ID)");
        }
        CoursesClientProperties.requirePositive(connectTimeout, PREFIX + "connect-timeout");
        CoursesClientProperties.requirePositive(readTimeout, PREFIX + "read-timeout");
        CoursesClientProperties.requirePositive(refreshMargin, PREFIX + "refresh-margin");
    }

    /**
     * Si hay secreto para pedir el token.
     *
     * @return true si el secreto no esta vacio
     */
    public boolean hasSecret() {
        return clientSecret != null && !clientSecret.isBlank();
    }

    /**
     * Cuanto puede tardar, como maximo, pedir el token.
     *
     * @return el tiempo de conexion mas el de lectura
     */
    public Duration maxDuration() {
        return connectTimeout.plus(readTimeout);
    }

    /**
     * Sin el secreto: un record lo imprimiria entero en cualquier log o mensaje de error.
     *
     * @return la configuracion con el secreto oculto
     */
    @Override
    public String toString() {
        return "ServiceTokenProperties[gatewayUrl=" + gatewayUrl + ", clientId=" + clientId
                + ", clientSecret=" + (hasSecret() ? "****" : "") + ", connectTimeout=" + connectTimeout
                + ", readTimeout=" + readTimeout + ", refreshMargin=" + refreshMargin + "]";
    }
}

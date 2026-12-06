package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.Locale;

/**
 * Como se llama al Tema 02 (Cursos y Matricula) a traves del gateway (HU23).
 *
 * <p>CA1: los tiempos limite de la consulta estan configurados explicitamente. Entran por
 * {@code app.clients.courses.*} y se validan al arrancar: un valor invalido frena el servicio
 * nombrando la propiedad, en lugar de descubrirse cuando Cursos se cae.</p>
 *
 * <p><strong>Por que la suma de los dos tiempos tiene que quedar por debajo de 3 s.</strong> No es el
 * corte del gateway (hoy 25 s en produccion, {@code config/api-gateway.env}): es un presupuesto propio, mas
 * exigente, porque esta consulta esta en el camino del alumno. Si tardara mas, el alumno sentiria el sistema
 * trabado; cortar antes deja margen para contestar nosotros, con un error que dice que paso. El cliente del
 * LLM (HU91), fuera del camino del alumno, usa su propio tope de 25 s.</p>
 *
 * @param gatewayUrl     direccion del gateway; las llamadas salen por ahi, nunca al host de Cursos
 * @param connectTimeout cuanto se espera para abrir la conexion
 * @param readTimeout    cuanto se espera la respuesta una vez conectado
 * @param retryAfter     cuanto se le pide esperar a quien nos llamo cuando Cursos no responde
 */
@ConfigurationProperties(prefix = "app.clients.courses")
public record CoursesClientProperties(URI gatewayUrl, Duration connectTimeout, Duration readTimeout,
                                      Duration retryAfter) {

    /**
     * Presupuesto de tiempo de los clientes en el camino del alumno (Cursos y el token), elegido muy por
     * debajo del corte real del gateway (25 s en produccion, {@code config/api-gateway.env}). No es el corte
     * del gateway: es un tope propio para que el alumno no espere. El cliente del LLM usa su propio tope.
     */
    public static final Duration STUDENT_PATH_BUDGET = Duration.ofSeconds(3);

    /** El {@code Retry-After} se expresa en segundos enteros: menos de uno no se puede decir. */
    private static final Duration MIN_RETRY_AFTER = Duration.ofSeconds(1);

    /** Prefijo de las propiedades, para nombrarlas en los mensajes. */
    private static final String PREFIX = "app.clients.courses.";

    /**
     * Valida la configuracion.
     *
     * @param gatewayUrl     direccion del gateway
     * @param connectTimeout tiempo limite para conectar
     * @param readTimeout    tiempo limite para leer la respuesta
     * @param retryAfter     espera sugerida ante una falla
     * @throws IllegalArgumentException si falta un valor, no es positivo o los tiempos no dejan margen
     */
    public CoursesClientProperties {
        requireHttpUrl(gatewayUrl, PREFIX + "gateway-url");
        requirePositive(connectTimeout, PREFIX + "connect-timeout");
        requirePositive(readTimeout, PREFIX + "read-timeout");
        if (connectTimeout.plus(readTimeout).compareTo(STUDENT_PATH_BUDGET) >= 0) {
            throw new IllegalArgumentException("app.clients.courses.connect-timeout + app.clients.courses.read-timeout "
                    + "tiene que quedar por debajo de " + STUDENT_PATH_BUDGET.toSeconds()
                    + " s, el presupuesto del camino del alumno");
        }
        requirePositive(retryAfter, PREFIX + "retry-after");
        if (retryAfter.compareTo(MIN_RETRY_AFTER) < 0) {
            throw new IllegalArgumentException("app.clients.courses.retry-after tiene que ser de al menos un segundo: "
                    + "el header Retry-After se expresa en segundos");
        }
    }

    /**
     * Comprueba que pedir el token y consultar a Cursos, uno detras del otro, quepan en el presupuesto del alumno.
     *
     * <p>Pasa cuando el token guardado vencio: los dos pedidos salen en la misma request que nos llego.</p>
     *
     * @param token la configuracion del pedido del token
     * @throws IllegalArgumentException si la suma de los cuatro tiempos limite no deja margen
     */
    public void requireRoomForToken(final ServiceTokenProperties token) {
        if (connectTimeout.plus(readTimeout).plus(token.maxDuration()).compareTo(STUDENT_PATH_BUDGET) >= 0) {
            throw new IllegalArgumentException("app.service-token.connect-timeout + app.service-token.read-timeout + "
                    + PREFIX + "connect-timeout + " + PREFIX + "read-timeout tiene que quedar por debajo de "
                    + STUDENT_PATH_BUDGET.toSeconds() + " s: si el token vencio, se piden los dos en la misma request");
        }
    }

    /**
     * Exige una URL http o https con host.
     *
     * @param url      la URL configurada
     * @param property el nombre de la propiedad, para el mensaje
     * @throws IllegalArgumentException si no es una URL http o https con host
     */
    static void requireHttpUrl(final URI url, final String property) {
        final String scheme = url == null ? null : url.getScheme();
        if (scheme == null || url.getHost() == null
                || !"http".equals(scheme.toLowerCase(Locale.ROOT)) && !"https".equals(scheme.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException(property + " tiene que ser una URL http o https "
                    + "con host, por ejemplo http://api-gateway:8080");
        }
    }

    /**
     * Exige una duracion positiva.
     *
     * @param value    la duracion configurada
     * @param property el nombre de la propiedad, para el mensaje
     * @throws IllegalArgumentException si falta o no es positiva
     */
    static void requirePositive(final Duration value, final String property) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(property + " es obligatorio y tiene que ser positivo");
        }
    }
}

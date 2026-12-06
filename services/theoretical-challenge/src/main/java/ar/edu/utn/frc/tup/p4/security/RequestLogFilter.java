package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Deja una linea de log por request y pone la correlacion en el MDC.
 *
 * <p>El {@code X-Request-Id} viene del gateway y es el mismo numero en los
 * catorce servicios: es lo que permite juntar los pedazos de una operacion que
 * cruzo media plataforma. Si no viene, generamos uno y lo devolvemos en la
 * respuesta, asi el que llamo puede citarlo. Tambien generamos uno si el que
 * llega no cumple {@code [A-Za-z0-9._-]{1,64}}, el formato del contrato del
 * gateway: un valor libre termina textual en cada linea de log, y con un salto
 * de linea adentro sirve para fabricar lineas falsas.</p>
 *
 * <p>El {@code traceId} y el {@code spanId} NO los pone este filtro: los pone
 * Micrometer Tracing, que lee el {@code traceparent} del gateway y abre un span
 * hijo (o una traza nueva si el header no viene o viene mal armado). Para que
 * esten en el MDC cuando se escribe la linea, el filtro corre adentro del de
 * observacion; ver {@code FiltersConfig}.</p>
 *
 * <p><strong>Lo que esta linea no incluye, a proposito:</strong> ni el body, ni
 * los headers, ni el query string. Los dos primeros llevan respuestas de alumnos
 * y tokens; el tercero es donde suelen viajar los tokens cuando alguien los pone
 * en la URL. Se loguea el path y nada mas.</p>
 *
 * <p><strong>Deuda conocida: async y dispatch de error.</strong> La linea se
 * escribe cuando vuelve el hilo del servlet. Si algun dia un controller devuelve
 * un tipo asincrono, el trabajo sigue en otro hilo, el MDC ya se limpio y esa
 * parte queda sin correlacion. Ademas {@code OncePerRequestFilter} saltea el
 * dispatch {@code ERROR} por defecto, asi que una excepcion manejada por el
 * contenedor puede quedar sin linea o registrada con el status previo al error.
 * Hoy no tenemos codigo asincrono y no se toca por eso; el dia que aparezca, hay
 * que revisar {@code shouldNotFilterAsyncDispatch} y registrar el filtro tambien
 * para {@code DispatcherType.ERROR}.</p>
 *
 * <p>Ojo con lo que este filtro NO garantiza: que nadie mas loguee el body. Eso
 * se escapa por otros lados -- Hibernate con {@code show-sql}, el binding de
 * parametros en TRACE, un {@code log.debug} de alguien. De eso se ocupa
 * {@code RequestLogFilterTest}, que lo verifica de punta a punta.</p>
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class RequestLogFilter extends OncePerRequestFilter {

    /** Clave del id de request dentro del MDC. */
    public static final String MDC_REQUEST_ID = "requestId";

    /** Clave del id de traza dentro del MDC. La llena Micrometer, no este filtro. */
    public static final String MDC_TRACE_ID = "traceId";

    /**
     * Formato aceptado para un {@code X-Request-Id} recibido: el mismo que acepta el gateway
     * (contrato {@code micro-to-micro-calls-with-a-service-token}). Si fuera mas estricto, un id
     * valido para el gateway se reemplazaria aca y la llamada a otro servicio saldria con otro
     * numero, cortando la correlacion (HU23). Sigue sin admitir espacios ni caracteres de control,
     * que alcanzarian para fabricar lineas falsas en el log.
     */
    static final Pattern VALID_REQUEST_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** Formato aceptado para loguear un {@code X-User-Id} o un {@code X-Service-Id}. */
    private static final Pattern VALID_IDENTITY = Pattern.compile("[A-Za-z0-9._:@-]{1,64}");

    /** Donde se escribe la unica linea que deja este filtro. */
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    @Override
    protected void doFilterInternal(final HttpServletRequest request,
                                    final HttpServletResponse response,
                                    final FilterChain filterChain) throws ServletException, IOException {
        final String requestId = requestId(request);
        final long start = System.nanoTime();

        MDC.put(MDC_REQUEST_ID, requestId);
        response.setHeader(IdentityHeaders.REQUEST_ID, requestId);

        try {
            filterChain.doFilter(request, response);
        } finally {
            final long milliseconds = (System.nanoTime() - start) / 1_000_000L;
            LOG.info("{} {} -> {} ({} ms) principal={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    milliseconds,
                    claimedIdentity(request));
            MDC.remove(MDC_REQUEST_ID);
        }
    }

    private static String requestId(final HttpServletRequest request) {
        final String received = request.getHeader(IdentityHeaders.REQUEST_ID);
        if (received == null || !VALID_REQUEST_ID.matcher(received.trim()).matches()) {
            return UUID.randomUUID().toString();
        }
        return received.trim();
    }

    /**
     * Arma la identidad para el log leyendo los headers, no el SecurityContext,
     * porque cuando esta linea se escribe la cadena de seguridad ya se limpio.
     * Es lo que el que llama AFIRMA ser (CI-77), y como tal hay que leerlo.
     * Se recorta igual que en {@code GatewayIdentityFilter}: un {@code " user"} que
     * autentica como persona no puede aparecer en el log como tipo invalido.
     *
     * @param request la request en curso
     * @return el tipo y el id de quien dice llamar, o "anonimo" si no lo dijo
     */
    private static String claimedIdentity(final HttpServletRequest request) {
        final String received = request.getHeader(IdentityHeaders.PRINCIPAL_TYPE);
        if (received == null || received.isBlank()) {
            return "anonimo";
        }
        final String type = received.trim();
        if (IdentityHeaders.PRINCIPAL_TYPE_SERVICE.equals(type)) {
            return "service:" + loggable(request.getHeader(IdentityHeaders.SERVICE_ID));
        }
        if (IdentityHeaders.PRINCIPAL_TYPE_USER.equals(type)) {
            return "user:" + loggable(request.getHeader(IdentityHeaders.USER_ID));
        }
        return "tipo-invalido";
    }

    /**
     * El id tal como llego si cumple el formato, o una marca si no. Es la misma regla que el
     * {@code X-Request-Id}: un valor libre termina textual en la linea de log, y detras del
     * gateway nunca llega uno asi, asi que si llega vale la pena que se note.
     *
     * @param id el valor del header
     * @return el id, o {@code invalido} si no cumple el formato
     */
    private static String loggable(final String id) {
        if (id == null) {
            return "sin-id";
        }
        final String trimmed = id.trim();
        return VALID_IDENTITY.matcher(trimmed).matches() ? trimmed : "invalido";
    }
}

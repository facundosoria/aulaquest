package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Pone X-Request-Id y el traceId/spanId de traceparent en el MDC, una linea por
 * request. El patron sigue al CorrelationIdFilter del gateway (acepta ':' y
 * hasta 128): si descartara algo que el gateway si propaga, la correlacion se
 * cortaria en silencio. Nunca registra cuerpos, tokens ni Authorization.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class RequestLogFilter extends OncePerRequestFilter {

    /** Logger de una linea por request. */
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    /** Identificadores aceptados, igual que en el gateway. */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** Largo del traceId en el formato W3C traceparent. */
    private static final int TRACE_ID_LENGTH = 32;

    /** Largo del spanId en el formato W3C traceparent. */
    private static final int SPAN_ID_LENGTH = 16;

    /** Nanosegundos en un milisegundo. */
    private static final long NANOS_PER_MILLI = 1_000_000L;

    /** Copia los identificadores de correlacion al MDC y loguea el request. */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        String traceparent = request.getHeader("traceparent");
        putInMdc("requestId", request.getHeader(IdentityHeaders.REQUEST_ID));
        putInMdc("traceparent", traceparent);
        putInMdc("traceId", segmentOf(traceparent, 1, TRACE_ID_LENGTH));
        putInMdc("spanId", segmentOf(traceparent, 2, SPAN_ID_LENGTH));
        try {
            filterChain.doFilter(request, response);
        } finally {
            LOG.info("{} {} -> {} ({} ms)",
                    request.getMethod(),
                    request.getRequestURI(),
                    response.getStatus(),
                    (System.nanoTime() - startNanos) / NANOS_PER_MILLI);
            MDC.remove("requestId");
            MDC.remove("traceparent");
            MDC.remove("traceId");
            MDC.remove("spanId");
        }
    }

    private void putInMdc(String key, String value) {
        if (value != null && VALID_ID.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }

    /**
     * Extrae un tramo del traceparent W3C 00-{trace32}-{span16}-{flags}.
     *
     * @param traceparent valor de la cabecera, puede ser nulo
     * @param index posicion del tramo buscado
     * @param length digitos hexadecimales esperados
     * @return el tramo, o null si no cumple el formato
     */
    private String segmentOf(String traceparent, int index, int length) {
        if (traceparent == null) {
            return null;
        }
        String[] parts = traceparent.split("-");
        if (parts.length <= index) {
            return null;
        }
        return parts[index].matches("[0-9a-f]{" + length + "}") ? parts[index] : null;
    }
}

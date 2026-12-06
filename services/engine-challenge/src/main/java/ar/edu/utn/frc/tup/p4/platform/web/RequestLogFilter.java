package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Stores request and trace identifiers in the MDC. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public final class RequestLogFilter extends OncePerRequestFilter {

    /** Access logger: one line per request, without bodies or sensitive headers. */
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    /** Matches the Gateway CorrelationIdFilter format. */
    private static final Pattern ID_VALIDO = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** Nanoseconds per millisecond for the logged response time. */
    private static final long NANOS_POR_MS = 1_000_000L;

    /** Minimum number of segments in a valid {@code traceparent}. */
    private static final int SEGMENTOS_TRACEPARENT = 3;

    /** Minimum number of segments required to extract a {@code spanId}. */
    private static final int SEGMENTOS_SPANID = 4;

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        long inicio = System.nanoTime();
        String traceparent = req.getHeader("traceparent");
        putInMdc("requestId", req.getHeader(IdentityHeaders.REQUEST_ID));
        putInMdc("traceId", traceIdFrom(traceparent));
        putInMdc("spanId", spanIdFrom(traceparent));
        try {
            chain.doFilter(req, res);
        } finally {
            LOG.info(
                    "{} {} -> {} ({} ms)",
                    req.getMethod(),
                    req.getRequestURI(),
                    res.getStatus(),
                    (System.nanoTime() - inicio) / NANOS_POR_MS);
            MDC.remove("requestId");
            MDC.remove("traceId");
            MDC.remove("spanId");
        }
    }

    private void putInMdc(String key, String value) {
        if (value != null && ID_VALIDO.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }

    private String traceIdFrom(String traceparent) {
        if (traceparent == null) {
            return null;
        }
        String[] partes = traceparent.split("-");
        return partes.length >= SEGMENTOS_TRACEPARENT && partes[1].matches("[0-9a-f]{32}") ? partes[1] : null;
    }

    private String spanIdFrom(String traceparent) {
        if (traceparent == null) {
            return null;
        }
        String[] partes = traceparent.split("-");
        return partes.length >= SEGMENTOS_SPANID && partes[2].matches("[0-9a-f]{16}") ? partes[2] : null;
    }
}

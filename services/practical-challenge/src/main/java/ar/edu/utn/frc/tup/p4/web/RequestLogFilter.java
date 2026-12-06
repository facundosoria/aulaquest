package ar.edu.utn.frc.tup.p4.web;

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
 * Microservice-side traceability. Puts the `traceparent` `traceId` in the MDC
 * and emits ONE line per request. The `X-Request-Id` correlation is owned by
 * {@link RequestIdMdcFilter}, which runs before this filter. Never logs bodies,
 * tokens or Authorization.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class RequestLogFilter extends OncePerRequestFilter {

    /**
     * Filter logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    /**
     * Pattern of accepted ids, aligned with the gateway.
     */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /**
     * Nanoseconds in one millisecond.
     */
    private static final int NANOS_PER_MILLISECOND = 1_000_000;

    /**
     * Minimum number of parts in a valid traceparent.
     */
    private static final int TRACEPARENT_PARTS = 3;

    /**
     * Logs traceId and one line per request.
     * @param request the incoming request
     * @param response the outgoing response
     * @param chain the filter chain
     * @throws ServletException if a later filter fails
     * @throws IOException if the request I/O fails
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        long startNanos = System.nanoTime();
        putInMdc("traceId", traceIdFrom(request.getHeader("traceparent")));
        try {
            chain.doFilter(request, response);
        } finally {
            LOG.info("{} {} -> {} ({} ms)", request.getMethod(), request.getRequestURI(),
                    response.getStatus(), (System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND);
            MDC.remove("traceId");
        }
    }

    private void putInMdc(String key, String value) {
        if (value != null && VALID_ID.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }

    /**
     * Extracts the traceId from a W3C traceparent.
     * @param traceparent the header, may be null
     * @return the traceId or null when the format is not valid
     */
    private String traceIdFrom(String traceparent) {
        if (traceparent == null) {
            return null;
        }
        String[] parts = traceparent.split("-");
        return parts.length >= TRACEPARENT_PARTS && parts[1].matches("[0-9a-f]{32}") ? parts[1] : null;
    }
}

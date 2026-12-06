package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Filter that extracts, validates, and logs the incoming {@code X-Request-Id}
 * together with the {@code traceId}/{@code spanId} pair from the W3C
 * {@code traceparent} header, for distributed tracing. Aligned with the
 * gateway's own correlation-id filter: accepts {@code :} and up to 128
 * characters (if this filter discarded what the gateway propagates, the
 * correlation would break silently). Never logs bodies, tokens or
 * Authorization.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@NoArgsConstructor
public class RequestLogFilter extends OncePerRequestFilter {

    /**
     * Pattern for validating sanitized ids (request id, trace id, span id)
     * according to the API Gateway specifications.
     */
    private static final Pattern VALID_ID = Pattern.compile("^[A-Za-z0-9._:-]{1,128}$");

    /**
     * Pattern matching a 32 hex character W3C trace id.
     */
    private static final Pattern TRACE_ID_HEX = Pattern.compile("[0-9a-f]{32}");

    /**
     * Pattern matching a 16 hex character W3C span id.
     */
    private static final Pattern SPAN_ID_HEX = Pattern.compile("[0-9a-f]{16}");

    /**
     * Minimum number of {@code traceparent} segments needed to read a trace id.
     */
    private static final int TRACEPARENT_TRACE_ID_INDEX = 1;

    /**
     * Minimum number of {@code traceparent} segments needed to read a span id.
     */
    private static final int TRACEPARENT_SPAN_ID_INDEX = 2;

    /**
     * Key used in MDC context for the request id.
     */
    public static final String MDC_REQUEST_ID_KEY = "requestId";

    /**
     * Key used in MDC context for the W3C trace id.
     */
    public static final String MDC_TRACE_ID_KEY = "traceId";

    /**
     * Key used in MDC context for the W3C span id.
     */
    public static final String MDC_SPAN_ID_KEY = "spanId";

    /**
     * Extracts and validates the {@code X-Request-Id} header and the
     * {@code traceparent}-derived {@code traceId}/{@code spanId}, populates
     * MDC, and logs the request.
     *
     * @param request the current HTTP request
     * @param response the current HTTP response
     * @param filterChain the servlet filter chain
     * @throws ServletException in case of servlet errors
     * @throws IOException in case of I/O errors
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String traceparent = request.getHeader("traceparent");
        putInMdc(MDC_REQUEST_ID_KEY, request.getHeader(IdentityHeaders.REQUEST_ID));
        putInMdc(MDC_TRACE_ID_KEY, traceIdFrom(traceparent));
        putInMdc(MDC_SPAN_ID_KEY, spanIdFrom(traceparent));

        try {
            filterChain.doFilter(request, response);
        } finally {
            log.info("{} {} -> {}", request.getMethod(), request.getRequestURI(), response.getStatus());
            MDC.remove(MDC_REQUEST_ID_KEY);
            MDC.remove(MDC_TRACE_ID_KEY);
            MDC.remove(MDC_SPAN_ID_KEY);
        }
    }

    /**
     * Puts a value into MDC under the given key, when it is present and
     * passes {@link #VALID_ID}.
     *
     * @param key the MDC key
     * @param value the candidate value
     */
    private void putInMdc(String key, String value) {
        if (value != null && VALID_ID.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }

    /**
     * Extracts the trace id from a W3C {@code traceparent} header:
     * {@code 00-{traceId 32 hex}-{spanId 16 hex}-{flags}}.
     *
     * @param traceparent the raw header value
     * @return the trace id, or {@code null} when absent or malformed
     */
    private String traceIdFrom(String traceparent) {
        if (traceparent == null) {
            return null;
        }
        String[] parts = traceparent.split("-");
        return parts.length > TRACEPARENT_TRACE_ID_INDEX && TRACE_ID_HEX.matcher(parts[TRACEPARENT_TRACE_ID_INDEX]).matches()
                ? parts[TRACEPARENT_TRACE_ID_INDEX] : null;
    }

    /**
     * Extracts the span id from a W3C {@code traceparent} header.
     *
     * @param traceparent the raw header value
     * @return the span id, or {@code null} when absent or malformed
     */
    private String spanIdFrom(String traceparent) {
        if (traceparent == null) {
            return null;
        }
        String[] parts = traceparent.split("-");
        return parts.length > TRACEPARENT_SPAN_ID_INDEX && SPAN_ID_HEX.matcher(parts[TRACEPARENT_SPAN_ID_INDEX]).matches()
                ? parts[TRACEPARENT_SPAN_ID_INDEX] : null;
    }
}

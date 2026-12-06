package ar.edu.utn.frc.tup.p4.community.shared.web;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Puts {@code X-Request-Id} and the {@code traceId}/{@code spanId} of
 * {@code traceparent} into the MDC and logs ONE line per request. Aligned with
 * the gateway CorrelationIdFilter: it accepts ':' and up to 128 characters, so
 * what the gateway propagates is never discarded. Never logs bodies or tokens.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class RequestLogFilter extends OncePerRequestFilter {

    /** MDC key for the gateway correlation id. */
    static final String MDC_REQUEST_ID = "requestId";

    /** MDC key for the W3C trace id. */
    static final String MDC_TRACE_ID = "traceId";

    /** MDC key for the W3C span id. */
    static final String MDC_SPAN_ID = "spanId";

    /** Logger of this filter. */
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    /** Accepted shape of a correlation id. */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** W3C traceparent: {@code 00-{traceId 32 hex}-{spanId 16 hex}-{flags}}. */
    private static final Pattern TRACEPARENT =
            Pattern.compile("[0-9a-f]{2}-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}");

    /** Nanoseconds in a millisecond. */
    private static final long NANOS_PER_MILLI = 1_000_000L;

    /** Package-private: instantiated by Spring (and tests in this package). */
    RequestLogFilter() {
        super();
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest req, final HttpServletResponse res,
            final FilterChain chain) throws ServletException, IOException {
        final long startNanos = System.nanoTime();
        putInMdc(MDC_REQUEST_ID, req.getHeader(IdentityHeaders.REQUEST_ID));
        final String traceparent = req.getHeader("traceparent");
        final Matcher trace = traceparent == null ? null : TRACEPARENT.matcher(traceparent);
        if (trace != null && trace.matches()) {
            MDC.put(MDC_TRACE_ID, trace.group(1));
            MDC.put(MDC_SPAN_ID, trace.group(2));
        }
        try {
            chain.doFilter(req, res);
        } finally {
            LOG.info("{} {} -> {} ({} ms)", req.getMethod(), req.getRequestURI(),
                    res.getStatus(), (System.nanoTime() - startNanos) / NANOS_PER_MILLI);
            MDC.remove(MDC_REQUEST_ID);
            MDC.remove(MDC_TRACE_ID);
            MDC.remove(MDC_SPAN_ID);
        }
    }

    private void putInMdc(final String key, final String value) {
        if (value != null && VALID_ID.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }
}

package com.utn.socialnotifications.common.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class RequestLogFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(RequestLogFilter.class);

    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String[] MDC_KEYS = {"requestId", "request_id", "traceId", "trace_id", "span_id",
            "parent_span_id"};

    /**
     * An SSE timeout redispatches the same request. The ids have to be present on that dispatch too.
     *
     * @return false so the async dispatch is logged and gets an MDC.
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    /**
     * Error dispatches must keep the same ids as the request that failed.
     *
     * @return false so the error dispatch is logged and gets an MDC.
     */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(final HttpServletRequest request, final HttpServletResponse response,
                                    final FilterChain chain) throws ServletException, IOException {
        long start = System.nanoTime();
        String requestId = valid(request.getHeader("X-Request-Id"));
        String[] trace = traceParts(request.getHeader("traceparent"));
        put("requestId", requestId);
        put("request_id", requestId);
        put("traceId", trace[0]);
        put("trace_id", trace[0]);
        put("parent_span_id", trace[1]);
        put("span_id", trace[0] == null ? null : newSpanId());
        try {
            chain.doFilter(request, response);
        } finally {
            LOGGER.info("{} {} -> {} ({} ms)", request.getMethod(), request.getRequestURI(), response.getStatus(),
                    (System.nanoTime() - start) / 1_000_000);
            for (String key : MDC_KEYS) {
                MDC.remove(key);
            }
        }
    }

    private static void put(final String key, final String value) {
        if (value != null) {
            MDC.put(key, value);
        }
    }

    private static String valid(final String value) {
        if (value != null && VALID_ID.matcher(value).matches()) {
            return value;
        }
        return null;
    }

    /**
     * Reads the W3C trace id and the incoming span id. The service span id is generated separately.
     *
     * @param traceparent raw header, possibly null.
     * @return trace id at index 0 and parent span id at index 1. Either may be null.
     */
    private static String[] traceParts(final String traceparent) {
        String[] empty = {null, null};
        if (traceparent == null) {
            return empty;
        }
        String[] parts = traceparent.split("-");
        if (parts.length < 4 || !parts[1].matches("[0-9a-f]{32}") || !parts[2].matches("[0-9a-f]{16}")) {
            return empty;
        }
        return new String[] {parts[1], parts[2]};
    }

    private static String newSpanId() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}

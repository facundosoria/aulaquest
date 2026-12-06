package com.utn.tpi.roadmap.common.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Holds correlation headers while a Kafka record is processed. */
public final class CorrelationContext {

    /** W3C tracing header. */
    public static final String TRACEPARENT = "traceparent";

    /** Alternative request correlation header. */
    public static final String REQUEST_ID = "X-Request-Id";

    /** Correlation metadata on the current event thread. */
    private static final ThreadLocal<Values> CURRENT = new ThreadLocal<>();

    private CorrelationContext() {
    }

    /**
     * Opens a scope for the current Kafka record.
     * @param traceparent W3C trace header
     * @param requestId request identifier
     * @return scope that restores the previous metadata
     */
    public static Scope open(String traceparent, String requestId) {
        Values previous = CURRENT.get();
        CURRENT.set(new Values(traceparent, requestId));
        return new Scope(previous);
    }

    /**
     * Returns a correlation header from the event or HTTP request context.
     * @param name header name
     * @return current header value or null
     */
    public static String currentHeader(String name) {
        Values values = CURRENT.get();
        if (values != null) {
            return TRACEPARENT.equalsIgnoreCase(name) ? values.traceparent()
                    : REQUEST_ID.equalsIgnoreCase(name) ? values.requestId() : null;
        }
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return null;
        }
        HttpServletRequest request = servletAttributes.getRequest();
        return request.getHeader(name);
    }

    private record Values(String traceparent, @JsonProperty("request_id") String requestId) {
    }

    /** Restores the correlation values that were bound before opening this scope. */
    public static final class Scope implements AutoCloseable {
        /** Correlation values bound before this scope was opened. */
        private final Values previous;

        private Scope(Values previousValues) {
            this.previous = previousValues;
        }

        @Override
        public void close() {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}

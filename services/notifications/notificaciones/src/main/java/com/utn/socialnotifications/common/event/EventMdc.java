package com.utn.socialnotifications.common.event;

import java.util.regex.Pattern;
import org.slf4j.MDC;

public final class EventMdc {

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    public static void put(final String eventId, final String producer, final String templateId,
                           final String traceparent) {
        putIfValid("eventId", eventId);
        putIfValid("producer", producer);
        putIfValid("templateId", templateId);
        putIfValid("traceId", traceIdFrom(traceparent));
    }

    public static void clear() {
        MDC.remove("eventId");
        MDC.remove("producer");
        MDC.remove("templateId");
        MDC.remove("traceId");
    }

    private static void putIfValid(final String key, final String value) {
        if (value != null && VALID.matcher(value).matches()) {
            MDC.put(key, value);
        }
    }

    private static String traceIdFrom(final String traceparent) {
        if (traceparent == null) {
            return null;
        }
        String[] parts = traceparent.split("-");
        return parts.length >= 3 && parts[1].matches("[0-9a-f]{32}") ? parts[1] : null;
    }

    private EventMdc() {
    }
}

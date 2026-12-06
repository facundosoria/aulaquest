package com.utn.socialnotifications.common.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class EventMdcTest {

    @AfterEach
    void tearDown() {
        EventMdc.clear();
        MDC.clear();
    }

    @Test
    void putsValidValuesIntoMdc() {
        EventMdc.put("event-123", "producer-a", "EMAIL_2FA", null);
        assertEquals("event-123", MDC.get("eventId"));
        assertEquals("producer-a", MDC.get("producer"));
        assertEquals("EMAIL_2FA", MDC.get("templateId"));
        assertNull(MDC.get("traceId"));
    }

    @Test
    void skipsValuesThatDoNotMatchThePattern() {
        EventMdc.put("not valid!", "prod with space", "has space too!", null);
        assertNull(MDC.get("eventId"));
        assertNull(MDC.get("producer"));
        assertNull(MDC.get("templateId"));
    }

    @Test
    void extractsTraceIdFromTraceparent() {
        EventMdc.put("event-123", "producer-a", "EMAIL_2FA",
                "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01");
        assertEquals("0123456789abcdef0123456789abcdef", MDC.get("traceId"));
    }

    @Test
    void ignoresMalformedTraceparent() {
        EventMdc.put("event-123", "producer-a", "EMAIL_2FA", "00-tooshort-00");
        assertNull(MDC.get("traceId"));
    }

    @Test
    void ignoresNullTraceparent() {
        EventMdc.put("event-123", "producer-a", "EMAIL_2FA", null);
        assertNull(MDC.get("traceId"));
    }

    @Test
    void clearRemovesAllKeys() {
        EventMdc.put("event-123", "producer-a", "EMAIL_2FA", null);
        EventMdc.clear();
        assertNull(MDC.get("eventId"));
        assertNull(MDC.get("producer"));
        assertNull(MDC.get("templateId"));
        assertNull(MDC.get("traceId"));
    }
}
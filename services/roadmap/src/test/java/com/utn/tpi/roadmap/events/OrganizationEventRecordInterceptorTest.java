package com.utn.tpi.roadmap.events;

import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import com.utn.tpi.roadmap.common.web.CorrelationContext;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrganizationEventRecordInterceptorTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");

    @Test
    void bindsEnvelopeOrganizationForListenerAndClearsItAfterRecord() {
        OrganizationEventRecordInterceptor interceptor = interceptor();
        ConsumerRecord<String, String> record = record(ORGANIZATION_ID.toString());

        interceptor.intercept(record, null);

        assertEquals(ORGANIZATION_ID, OrganizationContext.requireCurrent());
        assertEquals("00-12345678901234567890123456789012-1234567890123456-01",
                CorrelationContext.currentHeader(CorrelationContext.TRACEPARENT));
        assertEquals("request-42", CorrelationContext.currentHeader(CorrelationContext.REQUEST_ID));
        interceptor.afterRecord(record, null);

        assertFalse(OrganizationContext.current().isPresent());
        assertNull(CorrelationContext.currentHeader(CorrelationContext.TRACEPARENT));
    }

    @Test
    void rejectsMismatchedHeaderBeforeListenerRuns() {
        OrganizationEventRecordInterceptor interceptor = interceptor();
        ConsumerRecord<String, String> record = record(
                "00000000-0000-4000-8000-000000000003");

        assertThrows(NonRetryableEventException.class, () -> interceptor.intercept(record, null));
        assertFalse(OrganizationContext.current().isPresent());
    }

    @Test
    void aRejectedRecordCannotReuseThePreviousOrganizationOrCorrelation() {
        OrganizationEventRecordInterceptor interceptor = interceptor();
        try {
            interceptor.intercept(record(ORGANIZATION_ID.toString()), null);
            assertEquals(ORGANIZATION_ID, OrganizationContext.requireCurrent());

            ConsumerRecord<String, String> mismatched = record(
                    "00000000-0000-4000-8000-000000000003");
            assertThrows(NonRetryableEventException.class, () -> interceptor.intercept(mismatched, null));

            assertFalse(OrganizationContext.current().isPresent());
            assertNull(CorrelationContext.currentHeader(CorrelationContext.TRACEPARENT));
            assertNull(CorrelationContext.currentHeader(CorrelationContext.REQUEST_ID));
        } finally {
            interceptor.clearThreadState(null);
        }
    }

    @Test
    void consumerThreadCleanupRemovesOrganizationAndCorrelationEvenWithoutAfterRecord() {
        OrganizationEventRecordInterceptor interceptor = interceptor();
        try {
            interceptor.intercept(record(ORGANIZATION_ID.toString()), null);
            interceptor.clearThreadState(null);

            assertFalse(OrganizationContext.current().isPresent());
            assertNull(CorrelationContext.currentHeader(CorrelationContext.TRACEPARENT));
            assertNull(CorrelationContext.currentHeader(CorrelationContext.REQUEST_ID));
            interceptor.clearThreadState(null);
            assertFalse(OrganizationContext.current().isPresent());
        } finally {
            interceptor.clearThreadState(null);
        }
    }

    @Test
    void consecutiveRecordsOnOneThreadUseTheirOwnOrganizations() {
        OrganizationEventRecordInterceptor interceptor = interceptor();
        UUID nextOrganization = UUID.fromString("00000000-0000-4000-8000-000000000003");
        ConsumerRecord<String, String> original = record(ORGANIZATION_ID.toString());
        ConsumerRecord<String, String> next = new ConsumerRecord<>("challenges.events", 0, 1L, "key",
                original.value().replace(ORGANIZATION_ID.toString(), nextOrganization.toString()));
        next.headers().add("organization_id", nextOrganization.toString().getBytes(StandardCharsets.UTF_8));
        try {
            interceptor.intercept(original, null);
            assertEquals(ORGANIZATION_ID, OrganizationContext.requireCurrent());
            interceptor.intercept(next, null);

            assertEquals(nextOrganization, OrganizationContext.requireCurrent());
            assertNull(CorrelationContext.currentHeader(CorrelationContext.REQUEST_ID));
            assertNull(CorrelationContext.currentHeader(CorrelationContext.TRACEPARENT));
            interceptor.afterRecord(next, null);
            assertFalse(OrganizationContext.current().isPresent());
        } finally {
            interceptor.clearThreadState(null);
        }
    }

    private static OrganizationEventRecordInterceptor interceptor() {
        return new OrganizationEventRecordInterceptor(new OrganizationEventPolicy());
    }

    private static ConsumerRecord<String, String> record(String headerOrganizationId) {
        String body = """
                {"event_id":"123e4567-e89b-12d3-a456-426614174000","event_type":"CHALLENGE_COMPLETED",
                 "event_version":1,"timestamp":"2026-09-27T15:30:00Z","producer":"motor",
                 "organization_id":"%s","payload":{}}
                """.formatted(ORGANIZATION_ID);
        ConsumerRecord<String, String> record = new ConsumerRecord<>("events", 0, 0L, "key", body);
        record.headers().add("organization_id", headerOrganizationId.getBytes(StandardCharsets.UTF_8));
        record.headers().add("traceparent",
                "00-12345678901234567890123456789012-1234567890123456-01".getBytes(StandardCharsets.UTF_8));
        record.headers().add("X-Request-Id", "request-42".getBytes(StandardCharsets.UTF_8));
        return record;
    }
}

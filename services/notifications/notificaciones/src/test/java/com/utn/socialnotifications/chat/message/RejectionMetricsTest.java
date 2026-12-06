package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RejectionMetricsTest {

    private RejectionMetrics rejectionMetrics;
    private MeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        rejectionMetrics = new RejectionMetrics(meterRegistry);
    }

    @Test
    void shouldRecordRejectionWithCorrectTags() {
        final UUID roomId = UUID.randomUUID();
        final UUID senderId = UUID.randomUUID();

        rejectionMetrics.record(ContentRejection.BLANK, roomId, senderId);

        final Counter counter = meterRegistry.find("chat.message.rejected")
                .tag("type", "BLANK")
                .counter();
        assertEquals(1.0, counter.count());
    }

    @Test
    void shouldIncrementCounterForSameType() {
        final UUID roomId = UUID.randomUUID();
        final UUID senderId = UUID.randomUUID();

        rejectionMetrics.record(ContentRejection.TOO_LONG, roomId, senderId);
        rejectionMetrics.record(ContentRejection.TOO_LONG, roomId, senderId);

        final Counter counter = meterRegistry.find("chat.message.rejected")
                .tag("type", "TOO_LONG")
                .counter();
        assertEquals(2.0, counter.count());
    }

    @Test
    void shouldNotLogContent() {
        final UUID roomId = UUID.randomUUID();
        final UUID senderId = UUID.randomUUID();

        rejectionMetrics.record(ContentRejection.UNSUPPORTED_CONTENT, roomId, senderId);

        final Counter counter = meterRegistry.find("chat.message.rejected")
                .tag("type", "UNSUPPORTED_CONTENT")
                .counter();
        assertEquals(1.0, counter.count());
    }

    @Test
    void shouldHandleNullType() {
        final UUID roomId = UUID.randomUUID();
        final UUID senderId = UUID.randomUUID();

        rejectionMetrics.record(null, roomId, senderId);

        final Counter counter = meterRegistry.find("chat.message.rejected").counter();
        assertEquals(null, counter);
    }
}

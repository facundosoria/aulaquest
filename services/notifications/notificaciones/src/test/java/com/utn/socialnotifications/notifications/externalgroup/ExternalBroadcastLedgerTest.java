package com.utn.socialnotifications.notifications.externalgroup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Each course event is posted to an external group once per consumer. */
class ExternalBroadcastLedgerTest {

    private final CourseExternalBroadcastRepository sent = mock(CourseExternalBroadcastRepository.class);
    private final ExternalBroadcastLedger ledger = new ExternalBroadcastLedger(sent,
            Clock.fixed(Instant.parse("2026-10-30T12:00:00Z"), ZoneOffset.UTC));

    @Test
    void marksAnEventOnceAndRemembersIt() {
        final UUID event = UUID.randomUUID();
        when(sent.existsById(new CourseExternalBroadcastId(event, "telegram"))).thenReturn(false, true);

        ledger.mark(event, "telegram");
        ledger.mark(event, "telegram");

        verify(sent).save(any(CourseExternalBroadcast.class));
        assertThat(ledger.marked(event, "telegram")).isTrue();
    }

    @Test
    void anEventWithoutIdIsNeverMarked() {
        ledger.mark(null, "telegram");

        assertThat(ledger.marked(null, "telegram")).isFalse();
        verify(sent, never()).save(any());
    }
}

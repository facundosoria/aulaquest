package com.utn.socialnotifications.notifications.channels.mail.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.repositories.MailLogRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MailLogPurgeJobTest {

    private final MailLogRepository repository = mock(MailLogRepository.class);

    private MailLogPurgeJob job(final int retentionDays) {
        return new MailLogPurgeJob(repository, new MailingProperties(null, null, retentionDays, null, null, Map.of()));
    }

    @Test
    void deletesRowsOlderThanConfiguredRetention() {
        job(30).purgeOldLogs();
        assertCutoffDays(30);
    }

    @Test
    void clampsRetentionToAtLeastOneDay() {
        job(0).purgeOldLogs();
        assertCutoffDays(1);
    }

    @Test
    void clampsRetentionToAtMostNinetyDays() {
        job(500).purgeOldLogs();
        assertCutoffDays(90);
    }

    private void assertCutoffDays(final int days) {
        ArgumentCaptor<Instant> captor = ArgumentCaptor.forClass(Instant.class);
        verify(repository).deleteOlderThan(captor.capture());
        Instant cutoff = captor.getValue();
        long deltaDays = ChronoUnit.DAYS.between(cutoff, Instant.now());
        assertEquals(days, deltaDays, 1);
    }
}
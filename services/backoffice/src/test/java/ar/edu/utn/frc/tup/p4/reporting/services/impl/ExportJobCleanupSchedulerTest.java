package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ExportJobCleanupSchedulerTest {

    @Mock
    private ExportJobRepository exportJobRepository;

    @Mock
    private TenantContext tenantContext;

    private ExportJobCleanupScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new ExportJobCleanupScheduler(exportJobRepository, tenantContext);
    }

    @Test
    @DisplayName("purgeExpiredJobs executes bulk update purging expired binary content")
    void purgeExpiredJobs_findsExpired_purgesContentBulk() {
        // GIVEN
        when(exportJobRepository.purgeAllExpiredJobs(eq(ExportStatus.COMPLETED), any(OffsetDateTime.class)))
                .thenReturn(3);

        // WHEN
        scheduler.purgeExpiredJobs();

        // THEN
        verify(exportJobRepository).purgeAllExpiredJobs(eq(ExportStatus.COMPLETED), any(OffsetDateTime.class));
        verify(tenantContext).applySystemScope();
    }

    @Test
    @DisplayName("purgeExpiredJobs when nothing was purged still runs the bulk update and logs nothing")
    void purgeExpiredJobs_nothingExpired_doesNotLog() {
        // GIVEN a capture of the scheduler logger and a repository that purges nothing
        Logger schedulerLogger = (Logger) LoggerFactory.getLogger(ExportJobCleanupScheduler.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        schedulerLogger.addAppender(logAppender);
        when(exportJobRepository.purgeAllExpiredJobs(eq(ExportStatus.COMPLETED), any(OffsetDateTime.class)))
                .thenReturn(0);

        try {
            // WHEN
            scheduler.purgeExpiredJobs();

            // THEN the bulk update ran and no log event was emitted
            verify(exportJobRepository).purgeAllExpiredJobs(eq(ExportStatus.COMPLETED), any(OffsetDateTime.class));
            assertTrue(logAppender.list.isEmpty());
        } finally {
            schedulerLogger.detachAppender(logAppender);
            logAppender.stop();
        }
    }

    @Test
    @DisplayName("purgeExpiredJobs passes the current UTC instant as the expiry cutoff")
    void purgeExpiredJobs_passesCurrentUtcCutoff() {
        // GIVEN
        OffsetDateTime before = OffsetDateTime.now(ZoneOffset.UTC);
        when(exportJobRepository.purgeAllExpiredJobs(eq(ExportStatus.COMPLETED), any(OffsetDateTime.class)))
                .thenReturn(1);

        // WHEN
        scheduler.purgeExpiredJobs();

        // THEN
        OffsetDateTime after = OffsetDateTime.now(ZoneOffset.UTC);
        ArgumentCaptor<OffsetDateTime> cutoffCaptor = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(exportJobRepository).purgeAllExpiredJobs(eq(ExportStatus.COMPLETED), cutoffCaptor.capture());
        OffsetDateTime cutoff = cutoffCaptor.getValue();
        assertTrue(!cutoff.isBefore(before.minusSeconds(1)) && !cutoff.isAfter(after.plusSeconds(1)));
        assertTrue(Duration.between(cutoff, after).abs().getSeconds() < 5);
    }
}

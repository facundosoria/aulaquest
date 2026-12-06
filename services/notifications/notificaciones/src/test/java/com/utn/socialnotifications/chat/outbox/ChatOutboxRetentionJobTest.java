package com.utn.socialnotifications.chat.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.socialnotifications.chat.model.ChatOutboxStatus;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;

/**
 * The retention job decides what may disappear from a table nobody else prunes, so these tests pin
 * the age it keeps, that it never issues an unbounded delete, and that the backlog it reports is
 * the one the operators see.
 */
@SuppressWarnings("PMD.CommentSize")
class ChatOutboxRetentionJobTest {

    /** Default published retention, in days. */
    private static final long PUBLISHED_DAYS = 7L;

    /** Default failed retention, in days. */
    private static final long FAILED_DAYS = 30L;

    /** Small bound so a test can observe the chunking. */
    private static final int BATCH = 2;

    /** High enough that the retention cases never warn. */
    private static final long THRESHOLD = 1000L;

    /** Outbox rows. */
    private final ChatOutboxEventRepository repository = mock(ChatOutboxEventRepository.class);

    /** Captures the meters the job registers. */
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    /** The job's own logger, so the warn decision is asserted instead of assumed. */
    private Logger logback;

    /** Collected events of the job's logger. */
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachLogAppender() {
        logback = (Logger) LoggerFactory.getLogger(ChatOutboxRetentionJob.class);
        appender = new ListAppender<>();
        appender.start();
        logback.addAppender(appender);
    }

    @AfterEach
    void detachLogAppender() {
        logback.detachAppender(appender);
    }

    @Test
    void deletesPublishedRowsOlderThanTheConfiguredAge() {
        job().purgeAndReportBacklog();

        assertThat(publishedCutoffDaysAgo()).isBetween(PUBLISHED_DAYS - 1, PUBLISHED_DAYS + 1);
    }

    @Test
    void deletesFailedRowsOlderThanTheConfiguredAge() {
        job().purgeAndReportBacklog();

        assertThat(failedCutoffDaysAgo()).isBetween(FAILED_DAYS - 1, FAILED_DAYS + 1);
    }

    @Test
    void deletesTheOldestRowsFirstInBoundedChunksUntilNothingIsLeft() {
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        when(repository.findPublishedIdsBefore(any(), eq(BATCH))).thenReturn(List.of(first, second), List.of());

        job().purgeAndReportBacklog();

        verify(repository, times(2)).findPublishedIdsBefore(any(), eq(BATCH));
        verify(repository).deleteAllByIdInBatch(List.of(first, second));
    }

    @Test
    void stopsAsSoonAsAChunkComesBackSmallerThanTheBound() {
        final UUID only = UUID.randomUUID();
        when(repository.findPublishedIdsBefore(any(), eq(BATCH))).thenReturn(List.of(only));

        job().purgeAndReportBacklog();

        verify(repository, times(1)).findPublishedIdsBefore(any(), eq(BATCH));
        verify(repository).deleteAllByIdInBatch(List.of(only));
    }

    @Test
    void warnsWhenTheBacklogIsAboveTheThreshold() {
        when(repository.countByStatus(ChatOutboxStatus.PENDING)).thenReturn(3L);

        job(PUBLISHED_DAYS, FAILED_DAYS, BATCH, 2L).purgeAndReportBacklog();

        assertThat(levels()).contains(Level.WARN);
    }

    @Test
    void keepsQuietWhenTheBacklogIsAtTheThreshold() {
        when(repository.countByStatus(ChatOutboxStatus.PENDING)).thenReturn(2L);

        job(PUBLISHED_DAYS, FAILED_DAYS, BATCH, 2L).purgeAndReportBacklog();

        assertThat(levels()).doesNotContain(Level.WARN);
    }

    @Test
    void thePendingBacklogGaugeReportsTheCount() {
        when(repository.countByStatus(ChatOutboxStatus.PENDING)).thenReturn(42L);

        job().purgeAndReportBacklog();

        assertThat(meterRegistry.get(ChatOutboxRetentionJob.BACKLOG_GAUGE).gauge().value()).isEqualTo(42.0D);
    }

    @Test
    void clampsRetentionToAtLeastOneDay() {
        job(0L, 0L, BATCH, THRESHOLD).purgeAndReportBacklog();

        assertThat(publishedCutoffDaysAgo()).isEqualTo(1L);
        assertThat(failedCutoffDaysAgo()).isEqualTo(1L);
    }

    private ChatOutboxRetentionJob job() {
        return job(PUBLISHED_DAYS, FAILED_DAYS, BATCH, THRESHOLD);
    }

    private ChatOutboxRetentionJob job(final long publishedDays,
                                       final long failedDays,
                                       final int batch,
                                       final long threshold) {
        return new ChatOutboxRetentionJob(repository, publishedDays, failedDays, batch, threshold, meterRegistry);
    }

    private long publishedCutoffDaysAgo() {
        final ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).findPublishedIdsBefore(cutoff.capture(), eq(BATCH));
        return ChronoUnit.DAYS.between(cutoff.getValue(), Instant.now());
    }

    private long failedCutoffDaysAgo() {
        final ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).findFailedIdsBefore(cutoff.capture(), eq(BATCH));
        return ChronoUnit.DAYS.between(cutoff.getValue(), Instant.now());
    }

    private List<Level> levels() {
        return appender.list.stream().map(ILoggingEvent::getLevel).toList();
    }
}

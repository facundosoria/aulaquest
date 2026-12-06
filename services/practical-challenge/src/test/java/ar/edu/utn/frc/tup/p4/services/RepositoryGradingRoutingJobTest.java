package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RepositoryGradingRoutingJobTest {

    private static final Instant NOW = Instant.parse("2026-11-02T20:27:11Z");
    private static final long RETRY_DELAY_MS = 10_000L;

    private final ExecutionJpaRepository executions = mock(ExecutionJpaRepository.class);
    private final RepositoryGradingRouteTrigger trigger = mock(RepositoryGradingRouteTrigger.class);
    private final TestClock clock = new TestClock(NOW);
    private final RepositoryGradingRoutingJob job = new RepositoryGradingRoutingJob(executions, trigger, clock);
    private final Logger logger = (Logger) LoggerFactory.getLogger(RepositoryGradingRoutingJob.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void attachAppender() {
        appender.start();
        logger.addAppender(appender);
        ReflectionTestUtils.setField(job, "batchSize", 2);
        ReflectionTestUtils.setField(job, "retryDelayMs", RETRY_DELAY_MS);
        ReflectionTestUtils.setField(job, "retryMaxDelayMs", 300_000L);
        ReflectionTestUtils.setField(job, "retryMaxAttempts", 8);
    }

    @AfterEach
    void detachAppender() {
        logger.detachAppender(appender);
    }

    @Test
    void oneInvalidRunDoesNotBlockTheBatchOrStarveLaterPages() {
        when(executions.findUnroutedGradingRuns(PageRequest.of(0, 2))).thenReturn(List.of("bad", "ready"));
        when(executions.findUnroutedGradingRuns(PageRequest.of(1, 2))).thenReturn(List.of("later"));
        when(trigger.afterInternalCorrection("bad")).thenThrow(new IllegalStateException("missing provenance"));

        job.tick();
        job.tick();
        job.tick();

        verify(trigger, times(1)).afterInternalCorrection("bad");
        verify(trigger, times(2)).afterInternalCorrection("ready");
        verify(trigger).afterInternalCorrection("later");
    }

    @Test
    void aConflictIsReportedOnceWithItsDetailAndNeverPreparedAgain() {
        when(executions.findUnroutedGradingRuns(any())).thenReturn(List.of("stuck"));
        when(trigger.afterInternalCorrection("stuck"))
                .thenThrow(new GradingPlanConflictException("The original grading run cannot be replaced by another delivery"));

        job.tick();
        job.tick();
        clock.advance(Duration.ofHours(1));
        job.tick();

        verify(trigger, times(1)).afterInternalCorrection("stuck");
        assertThat(warnings()).hasSize(1)
                .allSatisfy(message -> assertThat(message)
                        .contains("GRADING_ROUTING_QUARANTINED", "stuck",
                                "The original grading run cannot be replaced by another delivery"));
    }

    @Test
    void aTransientFailureWaitsBeforeTheNextAttemptAndRecovers() {
        when(executions.findUnroutedGradingRuns(any())).thenReturn(List.of("flaky"));
        when(trigger.afterInternalCorrection("flaky"))
                .thenThrow(new IllegalStateException("database unavailable"))
                .thenReturn(null);

        job.tick();
        job.tick();
        verify(trigger, times(1)).afterInternalCorrection("flaky");

        clock.advance(Duration.ofMillis(RETRY_DELAY_MS));
        job.tick();
        verify(trigger, times(2)).afterInternalCorrection("flaky");

        clock.advance(Duration.ofMillis(RETRY_DELAY_MS));
        job.tick();
        verify(trigger, times(3)).afterInternalCorrection("flaky");
        assertThat(warnings()).hasSize(1)
                .allSatisfy(message -> assertThat(message).contains("GRADING_ROUTING_DEFERRED", "database unavailable"));
    }

    @Test
    void aRunThatKeepsFailingIsAbandonedAfterTheConfiguredBudget() {
        ReflectionTestUtils.setField(job, "retryMaxAttempts", 3);
        when(executions.findUnroutedGradingRuns(any())).thenReturn(List.of("broken"));
        when(trigger.afterInternalCorrection("broken")).thenThrow(new IllegalStateException("still failing"));

        job.tick();
        clock.advance(Duration.ofMillis(RETRY_DELAY_MS));
        job.tick();
        clock.advance(Duration.ofMillis(RETRY_DELAY_MS * 2));
        job.tick();
        clock.advance(Duration.ofHours(1));
        job.tick();

        verify(trigger, times(3)).afterInternalCorrection("broken");
        assertThat(warnings()).hasSize(2);
        assertThat(warnings().get(1)).contains("GRADING_ROUTING_ABANDONED", "failures=3");
    }

    private List<String> warnings() {
        return appender.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private static final class TestClock extends Clock {

        private Instant now;

        private TestClock(Instant start) {
            now = start;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }
}

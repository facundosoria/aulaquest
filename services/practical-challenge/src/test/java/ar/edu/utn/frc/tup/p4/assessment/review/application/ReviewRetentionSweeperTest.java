package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewArchiveJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionJpaRepository;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The review retention keeps the ZIP for days and the session row for months. */
class ReviewRetentionSweeperTest {

    private static final Instant NOW = Instant.parse("2026-11-19T12:00:00Z");

    private final ReviewArchiveJpaRepository archives = mock(ReviewArchiveJpaRepository.class);
    private final ReviewSessionJpaRepository sessions = mock(ReviewSessionJpaRepository.class);

    @Test
    void deletesArchivesAtFourteenDaysAndSessionsAtNinety() {
        when(archives.deleteByCreatedAtBefore(any())).thenReturn(3);
        when(sessions.deleteByCreatedAtBefore(any())).thenReturn(1L);
        ReviewRetentionSweeper sweeper = new ReviewRetentionSweeper(archives, sessions,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(14), Duration.ofDays(90));

        sweeper.sweep();

        verify(archives).deleteByCreatedAtBefore(NOW.minus(Duration.ofDays(14)));
        verify(sessions).deleteByCreatedAtBefore(NOW.minus(Duration.ofDays(90)));
    }

    @Test
    void keepsTheConfiguredRetention() {
        ReviewRetentionSweeper sweeper = new ReviewRetentionSweeper(archives, sessions,
                Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofDays(7), Duration.ofDays(30));

        sweeper.sweep();

        verify(archives).deleteByCreatedAtBefore(NOW.minus(Duration.ofDays(7)));
        verify(sessions).deleteByCreatedAtBefore(NOW.minus(Duration.ofDays(30)));
    }
}

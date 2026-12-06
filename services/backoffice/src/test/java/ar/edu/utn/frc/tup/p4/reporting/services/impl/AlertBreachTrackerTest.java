package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertBreach;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertBreachRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Elapsed observation windows, with a controlled clock and no sleeps. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("H-10 sustained breach windows: elapsed duration, restarts and organization")
class AlertBreachTrackerTest {
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-10-26T12:00:00Z");
    private static final String COURSE = "COURSE-A";
    private static final UUID ORGANIZATION_ID = UUID.fromString("7a1c2e44-9b3d-4f10-8c55-2d6e9f0a1b23");

    @Mock
    private AlertBreachRepository repository;

    private AlertThreshold threshold;
    private AlertBreachTracker tracker;

    @BeforeEach
    void setUp() {
        threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setOrganizationId(ORGANIZATION_ID);
        threshold.setDurationMinutes(15);
        threshold.setUpdatedAt(NOW.minusDays(1));
        tracker = new AlertBreachTracker(repository,
                Clock.fixed(Instant.from(NOW), ZoneOffset.UTC));
    }

    @ParameterizedTest(name = "{1} s of a {0}-minute duration elapsed: ready = {2}")
    @DisplayName("ready: alerts once the configured duration, less one minute of scheduler slack, has elapsed")
    @CsvSource({
        "15,0,false", "15,839,false", "15,840,true", "15,898,true", "15,900,true",
        "45,1800,false", "45,2639,false", "45,2640,true", "45,2700,true"
    })
    void ready_elapsedBoundary_usesConfiguredDurationLessTolerance(final int durationMinutes,
                                                                   final long seconds,
                                                                   final boolean expected) {
        // GIVEN
        threshold.setDurationMinutes(durationMinutes);
        final AlertBreach breach = window(NOW.minusSeconds(seconds));
        when(repository.findByThresholdIdAndCourseId(threshold.getId(), COURSE))
                .thenReturn(Optional.of(breach));
        // WHEN
        final boolean ready = tracker.ready(threshold, COURSE);
        // THEN
        assertEquals(expected, ready);
    }

    @Test
    @DisplayName("ready: a threshold changed after the window started restarts it and does not alert")
    void ready_changedConfiguration_restartsWindow() {
        // GIVEN
        final AlertBreach breach = window(NOW.minusHours(1));
        breach.setThresholdUpdatedAt(NOW.minusDays(2));
        when(repository.findByThresholdIdAndCourseId(threshold.getId(), COURSE))
                .thenReturn(Optional.of(breach));
        // WHEN
        final boolean ready = tracker.ready(threshold, COURSE);
        // THEN
        assertFalse(ready);
        assertEquals(NOW, breach.getBreachSince());
        assertEquals(threshold.getUpdatedAt(), breach.getThresholdUpdatedAt());
        verify(repository).saveAndFlush(breach);
    }

    @Test
    @DisplayName("ready: a window missing after the start fails instead of alerting")
    void ready_missingWindow_failsWithoutAlert() {
        // GIVEN
        when(repository.findByThresholdIdAndCourseId(threshold.getId(), COURSE))
                .thenReturn(Optional.empty());
        // WHEN / THEN
        assertThrows(IllegalStateException.class, () -> tracker.ready(threshold, COURSE));
    }

    @Test
    @DisplayName("ready: the first breach starts the window in the organization of the threshold")
    void ready_firstBreach_startsWindowInTheThresholdOrganization() {
        // GIVEN
        when(repository.findByThresholdIdAndCourseId(threshold.getId(), COURSE))
                .thenReturn(Optional.of(window(NOW)));
        // WHEN
        tracker.ready(threshold, COURSE);
        // THEN
        verify(repository).start(ORGANIZATION_ID, threshold.getId(), COURSE, NOW, threshold.getUpdatedAt());
    }

    @Test
    @DisplayName("ready: a threshold without organization fails before writing a window")
    void ready_thresholdWithoutOrganization_failsBeforeWritingAWindow() {
        // GIVEN
        threshold.setOrganizationId(null);
        // WHEN / THEN
        assertThrows(NullPointerException.class, () -> tracker.ready(threshold, COURSE));
        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("ready: a platform threshold (null course) tracks and checks window with null courseId")
    void ready_platformThreshold_tracksAndChecksWithNullCourse() {
        // GIVEN
        final AlertBreach breach = window(NOW.minusMinutes(20));
        breach.setCourseId(null);
        when(repository.findByThresholdIdAndCourseId(threshold.getId(), null))
                .thenReturn(Optional.of(breach));

        // WHEN
        final boolean ready = tracker.ready(threshold, null);

        // THEN
        assertTrue(ready);
        verify(repository).start(ORGANIZATION_ID, threshold.getId(), null, NOW, threshold.getUpdatedAt());
        verify(repository).findByThresholdIdAndCourseId(threshold.getId(), null);
    }

    @Test
    @DisplayName("clear: clears window with null courseId for platform threshold")
    void clear_nullCourse_deletesFromRepository() {
        // WHEN
        tracker.clear(threshold.getId(), null);

        // THEN
        verify(repository).deleteByThresholdIdAndCourseId(threshold.getId(), null);
    }

    private AlertBreach window(final OffsetDateTime since) {
        final AlertBreach breach = new AlertBreach();
        breach.setId(UUID.randomUUID());
        breach.setOrganizationId(ORGANIZATION_ID);
        breach.setThresholdId(threshold.getId());
        breach.setCourseId(COURSE);
        breach.setBreachSince(since);
        breach.setThresholdUpdatedAt(threshold.getUpdatedAt());
        return breach;
    }
}

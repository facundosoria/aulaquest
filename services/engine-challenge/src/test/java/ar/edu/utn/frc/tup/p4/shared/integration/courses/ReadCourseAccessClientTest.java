package ar.edu.utn.frc.tup.p4.shared.integration.courses;

import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReadCourseAccessClientTest {
    private final UUID user = UUID.randomUUID();
    private final UUID cohort = UUID.randomUUID();
    private final UUID organization = UUID.randomUUID();
    private final CourseAccessClient fresh = mock(CourseAccessClient.class);
    private final Clock clock = mock(Clock.class);
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final ReadCourseAccessClient reads = new ReadCourseAccessClient(fresh, Duration.ofSeconds(45), clock);

    @Test
    void cachesTeachingRoleUntilExactExpiry() {
        when(clock.instant()).thenReturn(now);
        when(fresh.activeTeachingRole(user, cohort, organization))
                .thenReturn(Optional.of("PROFESSOR_READ_ONLY"), Optional.empty());

        assertEquals(Optional.of("PROFESSOR_READ_ONLY"), reads.activeTeachingRole(user, cohort, organization));
        when(clock.instant()).thenReturn(now.plusSeconds(44));
        assertEquals(Optional.of("PROFESSOR_READ_ONLY"), reads.activeTeachingRole(user, cohort, organization));
        verify(fresh).activeTeachingRole(user, cohort, organization);

        when(clock.instant()).thenReturn(now.plusSeconds(45));
        assertEquals(Optional.empty(), reads.activeTeachingRole(user, cohort, organization));
        verify(fresh, times(2)).activeTeachingRole(user, cohort, organization);
    }

    @Test
    void professorReadRefreshesAfterExpiryWithoutStaleFallback() {
        when(clock.instant()).thenReturn(now);
        when(fresh.belongsToProfessor(user, cohort, organization))
                .thenReturn(true).thenThrow(new CourseServiceUnavailableException()).thenReturn(false);
        assertTrue(reads.belongsToProfessor(user, cohort, organization));
        assertTrue(reads.belongsToProfessor(user, cohort, organization));
        verify(fresh).belongsToProfessor(user, cohort, organization);
        when(clock.instant()).thenReturn(now.plusSeconds(45));
        assertThrows(CourseServiceUnavailableException.class,
                () -> reads.belongsToProfessor(user, cohort, organization));
        assertFalse(reads.belongsToProfessor(user, cohort, organization));
    }

    @Test
    void cachesCohortAndEnrollmentAnswersWithTenantAndUserIsolation() {
        when(clock.instant()).thenReturn(now);
        when(fresh.belongsToOrganization(cohort, organization)).thenReturn(true);
        when(fresh.belongsToStudent(user, cohort, organization)).thenReturn(true);
        assertTrue(reads.belongsToOrganization(cohort, organization));
        assertTrue(reads.belongsToOrganization(cohort, organization));
        assertTrue(reads.belongsToStudent(user, cohort, organization));
        assertTrue(reads.belongsToStudent(user, cohort, organization));
        assertFalse(reads.belongsToOrganization(cohort, UUID.randomUUID()));
        assertFalse(reads.belongsToStudent(UUID.randomUUID(), cohort, organization));
        verify(fresh).belongsToOrganization(cohort, organization);
        verify(fresh).belongsToStudent(user, cohort, organization);
    }

    @Test
    void neverCachesNegativeAnswersOrFailures() {
        when(clock.instant()).thenReturn(now);
        when(fresh.belongsToProfessor(user, cohort, organization))
                .thenReturn(false).thenThrow(new CourseServiceUnavailableException()).thenReturn(true);
        assertFalse(reads.belongsToProfessor(user, cohort, organization));
        assertThrows(CourseServiceUnavailableException.class,
                () -> reads.belongsToProfessor(user, cohort, organization));
        assertTrue(reads.belongsToProfessor(user, cohort, organization));

        when(fresh.belongsToStudent(user, cohort, organization)).thenReturn(false, true);
        assertFalse(reads.belongsToStudent(user, cohort, organization));
        assertTrue(reads.belongsToStudent(user, cohort, organization));
        when(fresh.belongsToOrganization(cohort, organization))
                .thenThrow(new CourseServiceUnavailableException()).thenReturn(false, true);
        assertThrows(CourseServiceUnavailableException.class,
                () -> reads.belongsToOrganization(cohort, organization));
        assertFalse(reads.belongsToOrganization(cohort, organization));
        assertTrue(reads.belongsToOrganization(cohort, organization));
    }

    @Test
    void editorChecksAlwaysBypassCachedTeachingRole() {
        when(clock.instant()).thenReturn(now);
        when(fresh.belongsToProfessor(user, cohort, organization)).thenReturn(true);
        when(fresh.isEditorOf(user, cohort, organization)).thenReturn(true, false);
        assertTrue(reads.belongsToProfessor(user, cohort, organization));
        assertTrue(reads.isEditorOf(user, cohort, organization));
        assertFalse(reads.isEditorOf(user, cohort, organization));
        verify(fresh, times(2)).isEditorOf(user, cohort, organization);
    }

    @Test
    void zeroTtlDisablesCachingAndNegativeTtlIsRejected() {
        CourseAccessClient uncached = new ReadCourseAccessClient(fresh, Duration.ZERO,
                Clock.fixed(now, ZoneOffset.UTC));
        when(fresh.belongsToOrganization(cohort, organization)).thenReturn(true, false);
        assertTrue(uncached.belongsToOrganization(cohort, organization));
        assertFalse(uncached.belongsToOrganization(cohort, organization));
        assertThrows(IllegalArgumentException.class,
                () -> new ReadCourseAccessClient(fresh, Duration.ofSeconds(-1), clock));
    }

    @Test
    void evictsOldestAnswerAtCapacity() {
        when(clock.instant()).thenReturn(now);
        when(fresh.belongsToOrganization(cohort, organization)).thenReturn(true, false);
        assertTrue(reads.belongsToOrganization(cohort, organization));
        for (int index = 0; index < 4096; index++) {
            UUID anotherCohort = UUID.randomUUID();
            when(fresh.belongsToOrganization(anotherCohort, organization)).thenReturn(true);
            assertTrue(reads.belongsToOrganization(anotherCohort, organization));
        }
        assertFalse(reads.belongsToOrganization(cohort, organization));
    }
}

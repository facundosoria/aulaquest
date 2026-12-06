package com.utn.tpi.roadmap.services;

import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.courses.CourseParticipantsClient;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.repositories.RoadmapRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * El sync de matrícula no puede regrabar una foto vieja de {@code student_course}:
 * si entre la lectura y el guardado ProgressService actualizó XP o vidas, el
 * {@code save} completo los pisaría. El servicio debe usar un UPDATE dirigido.
 */
@ExtendWith(MockitoExtension.class)
class CourseCohortSyncServiceLostUpdateTest {

    @Mock
    private StudentCourseRepository studentCourses;

    @Mock
    private RoadmapRepository roadmaps;

    @Mock
    private CourseParticipantsClient participants;

    @Mock
    private MandatoryAvailabilityEvents mandatoryAvailability;

    @Test
    void activationDoesNotSaveAStaleSnapshot() {
        CourseCohortSyncService service = new CourseCohortSyncService(roadmaps, participants,
                mandatoryAvailability, new CohortEnrollmentWriter(studentCourses, mandatoryAvailability),
                new CohortEnrollmentSnapshots(Duration.ofSeconds(30), Ticker.systemTicker()));
        UUID courseCohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-10-01T10:00:00Z");
        StudentCourseEntity stale = new StudentCourseEntity();
        stale.setCourseCohortId(courseCohortId);
        stale.setStudentId(studentId);
        stale.setActive(false);
        stale.setTotalXp(0L);
        stale.setLives(3);
        when(studentCourses.activateIfLatestEvent(courseCohortId, studentId, occurredAt)).thenReturn(1);

        service.enrollStudent(courseCohortId, studentId, occurredAt);

        verify(studentCourses).activateIfLatestEvent(courseCohortId, studentId, occurredAt);
        verify(studentCourses, never()).save(any(StudentCourseEntity.class));
        assertFalse(stale.isActive());
        assertEquals(0L, stale.getTotalXp());
        assertEquals(3, stale.getLives());
    }
}

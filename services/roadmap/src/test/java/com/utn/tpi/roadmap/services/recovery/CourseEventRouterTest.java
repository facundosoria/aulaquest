package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.services.recovery.CourseEventSink.BadgesChanged;
import com.utn.tpi.roadmap.services.recovery.CourseEventSink.RoadmapsChanged;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * #508: el staff recibe todo; los alumnos, solo lo que no revela datos de otros y sin ids.
 */
@ExtendWith(MockitoExtension.class)
class CourseEventRouterTest {

    @Mock
    private RecoveryStreamService staff;

    @Mock
    private StudentStreamService students;

    @InjectMocks
    private CourseEventRouter router;

    private final UUID course = UUID.randomUUID();

    private final UUID student = UUID.randomUUID();

    private final UUID badge = UUID.randomUUID();

    @Test
    @DisplayName("progress_changed va al staff tal cual y los alumnos reciben ranking_changed sin datos")
    void progressChangedNotifiesStaffAndInvalidatesTheStudentsRanking() {
        Map<String, Object> payload = Map.of("student_id", student);

        router.publish(course, CourseEventSink.PROGRESS_CHANGED, payload);

        verify(staff).publish(course, CourseEventSink.PROGRESS_CHANGED, payload);
        verify(students).publishRankingChanged(course);
    }

    @Test
    @DisplayName("una insignia otorgada va al staff completa y al alumno que la ganó sin ids")
    void anAwardedBadgeGoesToTheStudentWhoEarnedItWithoutIds() {
        BadgesChanged awarded = new BadgesChanged(CourseEventSink.AWARDED, badge, student);

        router.publish(course, CourseEventSink.BADGES_CHANGED, awarded);

        verify(staff).publish(course, CourseEventSink.BADGES_CHANGED, awarded);
        verify(students).publishToStudent(course, student, CourseEventSink.BADGES_CHANGED,
                new BadgesChanged(CourseEventSink.AWARDED, null, null));
        verify(students, never()).publishToCourse(any(), any(), any());
    }

    @Test
    @DisplayName("una insignia otorgada sin alumno no se manda a ningún alumno")
    void anAwardedBadgeWithoutStudentGoesToNoStudent() {
        router.publish(course, CourseEventSink.BADGES_CHANGED,
                new BadgesChanged(CourseEventSink.AWARDED, null, null));

        verifyNoInteractions(students);
    }

    @Test
    @DisplayName("un cambio del catálogo va a todos los alumnos del curso sin el id de la insignia")
    void aCatalogChangeGoesToEveryStudentWithoutTheBadgeId() {
        BadgesChanged catalog = new BadgesChanged(CourseEventSink.CATALOG, badge, null);

        router.publish(course, CourseEventSink.BADGES_CHANGED, catalog);

        verify(staff).publish(course, CourseEventSink.BADGES_CHANGED, catalog);
        verify(students).publishToCourse(course, CourseEventSink.BADGES_CHANGED,
                new BadgesChanged(CourseEventSink.CATALOG, null, null));
    }

    @Test
    @DisplayName("los avisos de roadmaps y de recuperación son solo del staff")
    void roadmapAndRecoveryEventsAreStaffOnly() {
        RoadmapsChanged created = new RoadmapsChanged(CourseEventSink.CREATED, UUID.randomUUID());

        router.publish(course, CourseEventSink.ROADMAPS_CHANGED, created);
        router.publish(course, "recovery_job_updated", Map.of());

        verify(staff).publish(course, CourseEventSink.ROADMAPS_CHANGED, created);
        verify(staff).publish(course, "recovery_job_updated", Map.of());
        verifyNoInteractions(students);
    }

    @Test
    @DisplayName("sin cohorte no se avisa a ningún alumno")
    void withoutACourseNoStudentIsNotified() {
        router.publish(null, CourseEventSink.PROGRESS_CHANGED, Map.of());

        verifyNoInteractions(students);
    }
}

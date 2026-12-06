package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortCalibrationDue;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Covers which cohorts need the calibration alert and what the snapshot carries. */
@ExtendWith(MockitoExtension.class)
class CalibrationDueNotifierTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID COURSE_BASE_ID = UUID.randomUUID();
    private static final UUID CREATOR_ID = UUID.randomUUID();
    private static final List<CohortProfessorRole> TITULAR_ROLES = List.of(CohortProfessorRole.PROFESSOR);

    @Mock
    private CourseCohortProfessorRepository professorRepository;

    @Mock
    private ApplicationEventPublisher applicationEvents;

    private CalibrationDueNotifier notifier;

    @BeforeEach
    void setUp() {
        notifier = new CalibrationDueNotifier(professorRepository, applicationEvents);
    }

    /** A cohort that needs the alert: DRAFT, active, with AI, pending calibration, starting in 5 days. */
    private CourseCohort dueCohort() {
        CourseBase courseBase = mock(CourseBase.class);
        lenient().when(courseBase.getId()).thenReturn(COURSE_BASE_ID);
        LocalDate start = LocalDate.now().plusDays(5);
        CourseCohort cohort = new CourseCohort(courseBase, start, start.plusMonths(4));
        cohort.setId(COHORT_ID);
        cohort.setCreatedUser(CREATOR_ID);
        cohort.setAiEnabled(true);
        return cohort;
    }

    private CourseCohortProfessor titular(UUID professorId) {
        CourseCohortProfessor assignment = new CourseCohortProfessor();
        assignment.setProfessorId(professorId);
        assignment.setRole(CohortProfessorRole.PROFESSOR);
        assignment.setActive(true);
        return assignment;
    }

    private CourseCohortCalibrationDue capturedPayload() {
        ArgumentCaptor<CourseCohortCalibrationDue> captor = ArgumentCaptor.forClass(CourseCohortCalibrationDue.class);
        verify(applicationEvents).publishEvent(captor.capture());
        return captor.getValue();
    }

    @Test
    void announcesADueCohortWithItsActiveTitularProfessors() {
        UUID titularId = UUID.randomUUID();
        CourseCohort cohort = dueCohort();
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(COHORT_ID, TITULAR_ROLES))
                .thenReturn(List.of(titular(titularId)));

        notifier.notifyIfDue(cohort);

        CourseCohortCalibrationDue payload = capturedPayload();
        assertEquals(COHORT_ID, payload.courseCohortId());
        assertEquals(COURSE_BASE_ID, payload.courseBaseId());
        assertEquals(cohort.getStartDate(), payload.startDate());
        assertTrue(payload.aiEnabled());
        assertTrue(payload.active());
        assertEquals(ZoneId.systemDefault().getId(), payload.timeZone());
        assertEquals(List.of(titularId), payload.titularProfessorIds());
        assertEquals(CREATOR_ID, payload.createdByUserId());
        assertNotNull(payload.snapshotAt());
    }

    @Test
    void announcesADueCohortThatOnlyRequestedAi() {
        CourseCohort cohort = dueCohort();
        cohort.setAiEnabled(false);
        cohort.setAiRequestedAt(Instant.now());
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(COHORT_ID, TITULAR_ROLES))
                .thenReturn(List.of());

        notifier.notifyIfDue(cohort);

        CourseCohortCalibrationDue payload = capturedPayload();
        assertFalse(payload.aiEnabled());
        assertNotNull(payload.aiRequestedAt());
    }

    @Test
    void announcesADueCohortWithoutTitularsWithAnEmptyList() {
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(COHORT_ID, TITULAR_ROLES))
                .thenReturn(List.of());

        notifier.notifyIfDue(dueCohort());

        assertEquals(List.of(), capturedPayload().titularProfessorIds());
    }

    @Test
    void announcesACohortStartingToday() {
        CourseCohort cohort = dueCohort();
        cohort.setStartDate(LocalDate.now());

        assertTrue(notifier.requiresAlert(cohort));
    }

    @Test
    void announcesACohortStartingExactlyAWeekAhead() {
        CourseCohort cohort = dueCohort();
        cohort.setStartDate(LocalDate.now().plusDays(CalibrationDueNotifier.ALERT_WINDOW_DAYS));

        assertTrue(notifier.requiresAlert(cohort));
    }

    @Test
    void doesNotAnnounceACohortStartingLaterThanAWeek() {
        CourseCohort cohort = dueCohort();
        cohort.setStartDate(LocalDate.now().plusDays(CalibrationDueNotifier.ALERT_WINDOW_DAYS + 1L));

        notifier.notifyIfDue(cohort);

        verifyNoInteractions(applicationEvents, professorRepository);
    }

    @Test
    void doesNotAnnounceACohortWithoutAi() {
        CourseCohort cohort = dueCohort();
        cohort.setAiEnabled(false);

        notifier.notifyIfDue(cohort);

        verifyNoInteractions(applicationEvents, professorRepository);
    }

    @Test
    void doesNotAnnounceACohortWithApprovedCalibration() {
        CourseCohort cohort = dueCohort();
        cohort.setCalibrationStatus(CalibrationStatus.APPROVED);

        notifier.notifyIfDue(cohort);

        verifyNoInteractions(applicationEvents, professorRepository);
    }

    @Test
    void doesNotAnnounceACohortThatLeftDraft() {
        CourseCohort cohort = dueCohort();
        cohort.setStatus(CohortStatus.ACTIVE);

        notifier.notifyIfDue(cohort);

        verifyNoInteractions(applicationEvents, professorRepository);
    }

    @Test
    void announcesTheChangeWhenADueCohortTurnsAiOff() {
        CourseCohort cohort = dueCohort();
        cohort.setAiEnabled(false);
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(COHORT_ID, TITULAR_ROLES))
                .thenReturn(List.of());

        notifier.notifyChange(cohort, true);

        assertFalse(capturedPayload().aiEnabled());
    }

    @Test
    void announcesTheChangeWhenADueCohortMovesItsStartAway() {
        CourseCohort cohort = dueCohort();
        LocalDate laterStart = LocalDate.now().plusMonths(1);
        cohort.setStartDate(laterStart);
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(COHORT_ID, TITULAR_ROLES))
                .thenReturn(List.of());

        notifier.notifyChange(cohort, true);

        assertEquals(laterStart, capturedPayload().startDate());
    }

    @Test
    void ignoresAChangeOfACohortThatNeverNeededTheAlert() {
        CourseCohort cohort = dueCohort();
        cohort.setStartDate(LocalDate.now().plusMonths(1));

        notifier.notifyChange(cohort, false);

        verifyNoInteractions(applicationEvents, professorRepository);
    }

    @Test
    void doesNotAnnounceADeactivatedCohort() {
        CourseCohort cohort = dueCohort();
        cohort.deactivate();

        notifier.notifyIfDue(cohort);

        verifyNoInteractions(applicationEvents, professorRepository);
    }

    @Test
    void announcesTheDeactivationOfADueCohort() {
        CourseCohort cohort = dueCohort();
        cohort.deactivate();
        when(professorRepository.findByCourseCohortIdAndRoleInAndActiveTrue(COHORT_ID, TITULAR_ROLES))
                .thenReturn(List.of());

        notifier.notifyDeactivated(cohort);

        assertFalse(capturedPayload().active());
    }

    @Test
    void ignoresTheDeactivationOfACohortThatDidNotNeedTheAlert() {
        CourseCohort cohort = dueCohort();
        cohort.setAiEnabled(false);
        cohort.deactivate();

        notifier.notifyDeactivated(cohort);

        verifyNoInteractions(applicationEvents, professorRepository);
    }
}

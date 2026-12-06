package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAbsenceAlertState;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.StudentAbsenceAlert;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceAbsenceAlertStateRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.History;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.StudentHistory;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.StudentMetrics;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRosterService.RosterStudent;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AbsenceAlertEvaluatorTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private AttendanceHistoryService historyService;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private AttendanceAbsenceAlertStateRepository stateRepository;

    @Mock
    private ApplicationEventPublisher applicationEvents;

    private AbsenceAlertEvaluator evaluator;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        evaluator = new AbsenceAlertEvaluator(cohortRepository, historyService, settingsService,
                stateRepository, applicationEvents);
    }

    private void activeCohort() {
        AttendanceSettings settings = new AttendanceSettings();
        settings.setAbsenceThresholdType(AbsenceThresholdType.COUNT);
        settings.setAbsenceThresholdCount(3);
        activeCohort(settings);
    }

    private void activeCohort(AttendanceSettings settings) {
        CourseBase base = mock(CourseBase.class);
        when(base.getName()).thenReturn("Programación III");
        CourseCohort cohort = CourseCohort.builder().id(cohortId).status(CohortStatus.ACTIVE)
                .courseBase(base).build();
        when(cohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        when(settingsService.load(cohortId)).thenReturn(new SettingsWithStatuses(settings, List.of()));
    }

    private void history(boolean flagged) {
        StudentHistory row = new StudentHistory(new RosterStudent(studentId, "Ana", null, null),
                Map.of(), Map.of(), Map.of(),
                new StudentMetrics(new BigDecimal("3.00"), new BigDecimal("40.00"), flagged), null);
        when(historyService.loadClosedHistory(cohortId))
                .thenReturn(new History(List.of(), List.of(row), 5, null, flagged ? 1 : 0));
    }

    private void storedState(boolean flagged) {
        AttendanceAbsenceAlertState state = new AttendanceAbsenceAlertState();
        state.setCourseCohortId(cohortId);
        state.setStudentId(studentId);
        state.setFlagged(flagged);
        when(stateRepository.findByCourseCohortId(cohortId)).thenReturn(List.of(state));
    }

    @Test
    void aStudentWithoutStateWhoIsFlaggedIsAlertedAndStored() {
        activeCohort();
        history(true);
        when(stateRepository.findByCourseCohortId(cohortId)).thenReturn(List.of());

        assertEquals(1, evaluator.evaluate(cohortId));

        ArgumentCaptor<AttendanceAbsenceAlertState> saved = ArgumentCaptor.forClass(AttendanceAbsenceAlertState.class);
        verify(stateRepository).save(saved.capture());
        assertTrue(saved.getValue().isFlagged());
        assertNotNull(saved.getValue().getNotifiedAt());
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(applicationEvents).publishEvent(event.capture());
        StudentAbsenceAlert alert = (StudentAbsenceAlert) event.getValue();
        assertEquals(studentId, alert.studentId());
        assertEquals("Programación III", alert.courseName());
        assertEquals(3, alert.absences());
        assertEquals("COUNT", alert.thresholdType());
        assertEquals(3, alert.thresholdValue());
        assertEquals("/courses/" + cohortId, alert.targetUrl());
    }

    @Test
    void aStudentWhoStaysFlaggedIsNotAlertedAgain() {
        activeCohort();
        history(true);
        storedState(true);

        assertEquals(0, evaluator.evaluate(cohortId));

        verify(stateRepository, never()).save(any());
        verify(applicationEvents, never()).publishEvent(any(Object.class));
    }

    @Test
    void leavingTheAlertStoresItWithoutNotifyingAndEnteringAgainAlerts() {
        activeCohort();
        history(false);
        storedState(true);

        assertEquals(0, evaluator.evaluate(cohortId));

        ArgumentCaptor<AttendanceAbsenceAlertState> saved = ArgumentCaptor.forClass(AttendanceAbsenceAlertState.class);
        verify(stateRepository).save(saved.capture());
        assertFalse(saved.getValue().isFlagged());
        verify(applicationEvents, never()).publishEvent(any(Object.class));

        history(true);
        storedState(false);
        assertEquals(1, evaluator.evaluate(cohortId));
        verify(applicationEvents).publishEvent(any(StudentAbsenceAlert.class));
    }

    @Test
    void aStudentWhoIsNotFlaggedAndHasNoStateWritesNothing() {
        activeCohort();
        history(false);
        when(stateRepository.findByCourseCohortId(cohortId)).thenReturn(List.of());

        assertEquals(0, evaluator.evaluate(cohortId));

        verify(stateRepository, never()).save(any());
        verify(applicationEvents, never()).publishEvent(any(Object.class));
    }

    @Test
    void aCohortThatIsNotActiveRaisesNothing() {
        CourseCohort archived = CourseCohort.builder().id(cohortId).status(CohortStatus.ARCHIVED).build();
        when(cohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(archived));

        assertEquals(0, evaluator.evaluate(cohortId));

        verifyNoInteractions(historyService, stateRepository, applicationEvents);
    }

    @Test
    void theDisplayNameOfTheCohortIsUsedWhenItHasOne() {
        CourseCohort cohort = CourseCohort.builder().id(cohortId).status(CohortStatus.ACTIVE)
                .settings(Map.of("displayName", "Programación III 3K1")).build();
        when(cohortRepository.findByIdAndActiveTrueForUpdate(cohortId)).thenReturn(Optional.of(cohort));
        AttendanceSettings settings = new AttendanceSettings();
        settings.setAbsenceThresholdType(AbsenceThresholdType.COUNT);
        when(settingsService.load(cohortId)).thenReturn(new SettingsWithStatuses(settings, List.of()));
        history(true);
        when(stateRepository.findByCourseCohortId(cohortId)).thenReturn(List.of());

        evaluator.evaluate(cohortId);

        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(applicationEvents).publishEvent(event.capture());
        assertEquals("Programación III 3K1", ((StudentAbsenceAlert) event.getValue()).courseName());
    }

    @Test
    void percentThresholdsTravelWithTheirPercent() {
        AttendanceSettings settings = new AttendanceSettings();
        settings.setAbsenceThresholdType(AbsenceThresholdType.PERCENT);
        settings.setAbsenceThresholdPercent(50);
        activeCohort(settings);
        history(true);
        when(stateRepository.findByCourseCohortId(cohortId)).thenReturn(List.of());

        evaluator.evaluate(cohortId);

        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(applicationEvents).publishEvent(event.capture());
        StudentAbsenceAlert alert = (StudentAbsenceAlert) event.getValue();
        assertEquals("PERCENT", alert.thresholdType());
        assertEquals(50, alert.thresholdValue());
    }
}

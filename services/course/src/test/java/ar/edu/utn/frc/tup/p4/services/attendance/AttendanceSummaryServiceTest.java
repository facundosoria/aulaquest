package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSummaryService.StudentSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The weekly summary counts the closed classes of the range with the formulas of the history. */
@ExtendWith(MockitoExtension.class)
class AttendanceSummaryServiceTest {

    private static final LocalDate FROM = LocalDate.of(2026, 10, 14);

    private static final LocalDate TO = LocalDate.of(2026, 10, 20);

    @Mock
    private ClassSessionRepository classRepository;

    @Mock
    private AttendanceRecordRepository recordRepository;

    @Mock
    private CohortParticipantRepository participantRepository;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private CourseCohortRepository cohortRepository;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private final AttendanceStatus present = status(BigDecimal.ONE);
    private final AttendanceStatus absent = status(BigDecimal.ZERO);
    private final AttendanceStatus late = status(new BigDecimal("0.5"));
    private AttendanceSummaryService service;

    @BeforeEach
    void setUp() {
        service = new AttendanceSummaryService(classRepository, recordRepository, participantRepository,
                settingsService, new AttendanceMetrics(), cohortRepository);
    }

    private void enrolled() {
        when(participantRepository.existsAttendanceStudent(cohortId, studentId)).thenReturn(true);
        when(cohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(true);
    }

    private void withSettings() {
        AttendanceSettings settings = new AttendanceSettings();
        settings.setAbsenceThresholdType(AbsenceThresholdType.COUNT);
        settings.setAbsenceThresholdCount(3);
        when(settingsService.load(cohortId))
                .thenReturn(new SettingsWithStatuses(settings, List.of(present, absent, late)));
    }

    private void classesInRange(ClassSession... sessions) {
        when(classRepository.findByCourseCohortIdAndClassDateBetween(cohortId, FROM, TO))
                .thenReturn(List.of(sessions));
    }

    private static AttendanceStatus status(BigDecimal value) {
        AttendanceStatus status = new AttendanceStatus();
        status.setId(UUID.randomUUID());
        status.setValue(value);
        return status;
    }

    private ClassSession session(AttendanceMethod method, AttendanceClassStatus status) {
        ClassSession session = new ClassSession();
        session.setId(UUID.randomUUID());
        session.setCourseCohortId(cohortId);
        session.setMethod(method);
        session.setStatus(status);
        return session;
    }

    private AttendanceRecord record(ClassSession session, AttendanceStatus status) {
        AttendanceRecord record = new AttendanceRecord();
        record.setClassSessionId(session.getId());
        record.setStudentId(studentId);
        record.setStatusId(status.getId());
        return record;
    }

    @Test
    void summarizesTheClassesOfTheRange() {
        enrolled();
        withSettings();
        ClassSession monday = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        ClassSession wednesday = session(AttendanceMethod.QR, AttendanceClassStatus.CLOSED);
        ClassSession friday = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        classesInRange(monday, wednesday, friday);
        when(recordRepository.findByClassSessionIdInAndStudentId(
                List.of(monday.getId(), wednesday.getId(), friday.getId()), studentId))
                .thenReturn(List.of(record(monday, present), record(wednesday, absent), record(friday, present)));

        StudentSummary summary = service.summarize(cohortId, studentId, FROM, TO);

        assertThat(summary.courseCohortId()).isEqualTo(cohortId);
        assertThat(summary.studentId()).isEqualTo(studentId);
        assertThat(summary.from()).isEqualTo(FROM);
        assertThat(summary.to()).isEqualTo(TO);
        assertThat(summary.present()).isEqualByComparingTo("2");
        assertThat(summary.total()).isEqualTo(3);
        assertThat(summary.attendancePercent()).isEqualByComparingTo("66.67");
    }

    @Test
    void aClassWithoutMarkCountsAsAnAbsence() {
        enrolled();
        withSettings();
        ClassSession marked = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        ClassSession unmarked = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        classesInRange(marked, unmarked);
        when(recordRepository.findByClassSessionIdInAndStudentId(List.of(marked.getId(), unmarked.getId()), studentId))
                .thenReturn(List.of(record(marked, present)));

        StudentSummary summary = service.summarize(cohortId, studentId, FROM, TO);

        assertThat(summary.present()).isEqualByComparingTo("1");
        assertThat(summary.total()).isEqualTo(2);
        assertThat(summary.attendancePercent()).isEqualByComparingTo("50");
    }

    @Test
    void aLateMarkAddsTheValueOfItsStatus() {
        enrolled();
        withSettings();
        ClassSession first = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        ClassSession second = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        classesInRange(first, second);
        when(recordRepository.findByClassSessionIdInAndStudentId(List.of(first.getId(), second.getId()), studentId))
                .thenReturn(List.of(record(first, present), record(second, late)));

        StudentSummary summary = service.summarize(cohortId, studentId, FROM, TO);

        assertThat(summary.present()).isEqualByComparingTo("1.5");
        assertThat(summary.attendancePercent()).isEqualByComparingTo("75");
    }

    @Test
    void anOpenQrClassIsLeftOutUntilItCloses() {
        enrolled();
        withSettings();
        ClassSession closed = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        ClassSession openQr = session(AttendanceMethod.QR, AttendanceClassStatus.OPEN);
        classesInRange(closed, openQr);
        when(recordRepository.findByClassSessionIdInAndStudentId(List.of(closed.getId()), studentId))
                .thenReturn(List.of(record(closed, present)));

        StudentSummary summary = service.summarize(cohortId, studentId, FROM, TO);

        assertThat(summary.total()).isEqualTo(1);
        assertThat(summary.attendancePercent()).isEqualByComparingTo("100");
    }

    @Test
    void withoutClassesThePercentageIsNullAndNoSettingsAreCreated() {
        enrolled();
        classesInRange();

        StudentSummary summary = service.summarize(cohortId, studentId, FROM, TO);

        assertThat(summary.present()).isEqualByComparingTo("0");
        assertThat(summary.total()).isZero();
        assertThat(summary.attendancePercent()).isNull();
        verifyNoInteractions(settingsService, recordRepository);
    }

    @Test
    void aSingleDayRangeIsValid() {
        enrolled();
        when(classRepository.findByCourseCohortIdAndClassDateBetween(cohortId, FROM, FROM)).thenReturn(List.of());

        StudentSummary summary = service.summarize(cohortId, studentId, FROM, FROM);

        assertThat(summary.total()).isZero();
    }

    @Test
    void aStudentNotEnabledInTheCourseIsNotFound() {
        when(participantRepository.existsAttendanceStudent(cohortId, studentId)).thenReturn(false);

        assertThatThrownBy(() -> service.summarize(cohortId, studentId, FROM, TO))
                .isInstanceOfSatisfying(AttendanceRuleException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(error.getCode()).isEqualTo("NOT_IN_ROSTER");
                });
        verify(classRepository, never()).findByCourseCohortIdAndClassDateBetween(any(), any(), any());
    }

    @Test
    void aCohortOfAnotherOrganizationAnswersLikeAStudentNotInTheRoster() {
        when(participantRepository.existsAttendanceStudent(cohortId, studentId)).thenReturn(true);
        when(cohortRepository.existsByIdAndActiveTrue(cohortId)).thenReturn(false);

        assertThatThrownBy(() -> service.summarize(cohortId, studentId, FROM, TO))
                .isInstanceOfSatisfying(AttendanceRuleException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(error.getCode()).isEqualTo("NOT_IN_ROSTER");
                });
        verify(classRepository, never()).findByCourseCohortIdAndClassDateBetween(any(), any(), any());
    }

    @Test
    void aRangeThatEndsBeforeItStartsIsRejected() {
        assertThatThrownBy(() -> service.summarize(cohortId, studentId, TO, FROM))
                .isInstanceOfSatisfying(AttendanceRuleException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(error.getCode()).isEqualTo("INVALID_DATE_RANGE");
                });
        verifyNoInteractions(participantRepository, classRepository);
    }
}

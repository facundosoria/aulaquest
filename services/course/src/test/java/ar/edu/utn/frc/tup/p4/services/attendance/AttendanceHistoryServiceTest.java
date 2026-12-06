package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceStudentNoteRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.History;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService.StudentHistory;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRosterService.RosterStudent;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** A QR class still open counts in the history, but not in the one the absence alerts read. */
@ExtendWith(MockitoExtension.class)
class AttendanceHistoryServiceTest {

    @Mock
    private ClassSessionRepository classRepository;

    @Mock
    private AttendanceRecordRepository recordRepository;

    @Mock
    private AttendanceAccessService accessService;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private AttendanceRosterService rosterService;

    @Mock
    private AttendanceStudentNoteRepository noteRepository;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private AttendanceHistoryService service;

    @BeforeEach
    void setUp() {
        service = new AttendanceHistoryService(classRepository, recordRepository, accessService,
                settingsService, rosterService, new AttendanceMetrics(), noteRepository);

        AttendanceStatus present = status(BigDecimal.ONE);
        AttendanceStatus absent = status(BigDecimal.ZERO);
        AttendanceSettings settings = new AttendanceSettings();
        settings.setAbsenceThresholdType(AbsenceThresholdType.COUNT);
        settings.setAbsenceThresholdCount(2);
        when(settingsService.load(cohortId)).thenReturn(new SettingsWithStatuses(settings, List.of(present, absent)));

        ClassSession closedManual = session(AttendanceMethod.MANUAL, AttendanceClassStatus.CLOSED);
        ClassSession openQr = session(AttendanceMethod.QR, AttendanceClassStatus.OPEN);
        when(classRepository.findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(cohortId))
                .thenReturn(List.of(closedManual, openQr));

        AttendanceRecord inClosedClass = new AttendanceRecord();
        inClosedClass.setClassSessionId(closedManual.getId());
        inClosedClass.setStudentId(studentId);
        inClosedClass.setStatusId(present.getId());
        when(recordRepository.findByClassSessionIdIn(List.of(closedManual.getId(), openQr.getId())))
                .thenReturn(List.of(inClosedClass));

        when(rosterService.findRoster(cohortId)).thenReturn(List.of(new RosterStudent(studentId, "Ana", null, null)));
        when(noteRepository.findByCourseCohortId(cohortId)).thenReturn(List.of());
    }

    private AttendanceStatus status(BigDecimal value) {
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

    @Test
    void theHistoryCountsTheOpenQrClassAsAnAbsenceUntilTheStudentRegisters() {
        History history = service.loadHistory(cohortId);

        StudentHistory row = history.students().get(0);
        assertThat(history.classesGiven()).isEqualTo(2);
        assertThat(row.metrics().absences()).isEqualByComparingTo("1");
        assertThat(row.metrics().attendancePercent()).isEqualByComparingTo("50");
    }

    @Test
    void theClosedHistoryLeavesOutTheOpenQrClass() {
        History history = service.loadClosedHistory(cohortId);

        StudentHistory row = history.students().get(0);
        assertThat(history.classesGiven()).isEqualTo(1);
        assertThat(row.metrics().absences()).isEqualByComparingTo("0");
        assertThat(row.metrics().attendancePercent()).isEqualByComparingTo("100");
    }
}

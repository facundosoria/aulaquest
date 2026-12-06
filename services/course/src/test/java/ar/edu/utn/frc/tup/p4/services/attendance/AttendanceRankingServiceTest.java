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
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRankingService.Ranking;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRosterService.RosterStudent;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/** The ranking reads the same history as the tables: a QR class still open lowers the percent. */
@ExtendWith(MockitoExtension.class)
class AttendanceRankingServiceTest {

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

    @Test
    void theOpenQrClassCountsAsAnAbsenceInThePercent() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        AttendanceStatus present = new AttendanceStatus();
        present.setId(UUID.randomUUID());
        present.setValue(BigDecimal.ONE);
        AttendanceSettings settings = new AttendanceSettings();
        settings.setAbsenceThresholdType(AbsenceThresholdType.COUNT);
        when(settingsService.load(cohortId)).thenReturn(new SettingsWithStatuses(settings, List.of(present)));

        ClassSession closedManual = new ClassSession();
        closedManual.setId(UUID.randomUUID());
        closedManual.setMethod(AttendanceMethod.MANUAL);
        closedManual.setStatus(AttendanceClassStatus.CLOSED);
        ClassSession openQr = new ClassSession();
        openQr.setId(UUID.randomUUID());
        openQr.setMethod(AttendanceMethod.QR);
        openQr.setStatus(AttendanceClassStatus.OPEN);
        when(classRepository.findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(cohortId))
                .thenReturn(List.of(closedManual, openQr));

        AttendanceRecord mark = new AttendanceRecord();
        mark.setClassSessionId(closedManual.getId());
        mark.setStudentId(studentId);
        mark.setStatusId(present.getId());
        when(recordRepository.findByClassSessionIdIn(List.of(closedManual.getId(), openQr.getId())))
                .thenReturn(List.of(mark));
        when(rosterService.findRoster(cohortId)).thenReturn(List.of(new RosterStudent(studentId, "Ana", null, null)));
        when(noteRepository.findByCourseCohortId(cohortId)).thenReturn(List.of());

        AttendanceHistoryService history = new AttendanceHistoryService(classRepository, recordRepository,
                accessService, settingsService, rosterService, new AttendanceMetrics(), noteRepository);
        Ranking ranking = new AttendanceRankingService(accessService, history).getRanking(cohortId);

        assertThat(ranking.classesGiven()).isEqualTo(2);
        assertThat(ranking.entries()).hasSize(1);
        assertThat(ranking.entries().get(0).attendancePercent()).isEqualByComparingTo("50");
    }
}

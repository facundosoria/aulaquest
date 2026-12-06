package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceExportAudit;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceExportAuditRepository;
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
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttendanceExportServiceTest {

    @Mock
    private AttendanceHistoryService historyService;

    @Mock
    private AttendanceAccessService accessService;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private AttendanceExportAuditRepository auditRepository;

    private AttendanceExportService exportService;

    private final UUID cohortId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        exportService = new AttendanceExportService(historyService, accessService, settingsService, auditRepository);
    }

    @Test
    void exportThrowsForbiddenWhenUserCannotWrite() {
        CohortMembership readOnlyMembership = new CohortMembership(
                cohortId, ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole.PROFESSOR, true, false);
        when(accessService.requireRead(cohortId)).thenReturn(readOnlyMembership);

        assertThrows(ResponseStatusException.class, () -> exportService.export(cohortId));
    }

    @Test
    void exportGeneratesCsvWithBOMAndAuditsExecution() {
        CohortMembership writerMembership = new CohortMembership(
                cohortId, ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole.PROFESSOR, true, true);
        when(accessService.requireRead(cohortId)).thenReturn(writerMembership);
        when(accessService.currentUserId()).thenReturn(userId);

        UUID statusPresentId = UUID.randomUUID();
        AttendanceStatus presentStatus = new AttendanceStatus();
        presentStatus.setId(statusPresentId);
        presentStatus.setCode("PRESENT");
        presentStatus.setName("Presente");

        UUID statusJustifiedId = UUID.randomUUID();
        AttendanceStatus justifiedTag = new AttendanceStatus();
        justifiedTag.setId(statusJustifiedId);
        justifiedTag.setCode("JUSTIFIED");
        justifiedTag.setName("Justificada");

        UUID statusAbsentId = UUID.randomUUID();
        AttendanceStatus absentStatus = new AttendanceStatus();
        absentStatus.setId(statusAbsentId);
        absentStatus.setCode(AttendanceSettingsService.ABSENT_CODE);
        absentStatus.setName("Ausente Custom");

        SettingsWithStatuses settings = new SettingsWithStatuses(
                null, List.of(presentStatus, justifiedTag, absentStatus));
        when(settingsService.load(cohortId)).thenReturn(settings);

        ClassSession session1 = new ClassSession();
        session1.setId(UUID.randomUUID());
        session1.setClassDate(LocalDate.of(2026, 3, 1));
        session1.setLabel("Clase 1: Introducción, y setup");

        ClassSession session2 = new ClassSession();
        session2.setId(UUID.randomUUID());
        session2.setClassDate(LocalDate.of(2026, 3, 8));
        session2.setLabel(null);

        ClassSession session3 = new ClassSession();
        session3.setId(UUID.randomUUID());
        session3.setClassDate(LocalDate.of(2026, 3, 15));
        session3.setLabel("   ");

        // Student 1: regular student with formula in name and quote
        RosterStudent s1 = new RosterStudent(UUID.randomUUID(), "=John \"The Boss\"", "+123@test.com", null);
        StudentMetrics m1 = new StudentMetrics(BigDecimal.ONE, new BigDecimal("85.50"), true);
        StudentHistory h1 = new StudentHistory(
                s1,
                Map.of(session1.getId(), statusPresentId, session2.getId(), statusPresentId),
                Map.of(session1.getId(), Set.of(statusJustifiedId)),
                Map.of(),
                m1,
                null
        );

        // Student 2: student with null fields, no attendance recorded (falls back to absent), not flagged, null percent
        RosterStudent s2 = new RosterStudent(UUID.randomUUID(), null, null, null);
        StudentMetrics m2 = new StudentMetrics(BigDecimal.ZERO, null, false);
        StudentHistory h2 = new StudentHistory(
                s2,
                Map.of(),
                Map.of(),
                Map.of(),
                m2,
                null
        );

        History history = new History(List.of(session1, session2, session3), List.of(h1, h2), 3, BigDecimal.valueOf(85.5), 1);
        when(historyService.getHistory(cohortId)).thenReturn(history);

        byte[] result = exportService.export(cohortId);
        String csv = new String(result, StandardCharsets.UTF_8);

        assertThat(csv).startsWith("\uFEFF");
        assertThat(csv).contains("Alumno,Email");
        assertThat(csv).contains("\"2026-03-01 Clase 1: Introducción, y setup\"");
        assertThat(csv).contains("2026-03-08");
        assertThat(csv).contains("2026-03-15");
        assertThat(csv).contains("\"'=John \"\"The Boss\"\"\"");
        assertThat(csv).contains("'+123@test.com");
        assertThat(csv).contains("Presente (Justificada)");
        assertThat(csv).contains("Ausente Custom");
        assertThat(csv).contains("85.50");
        assertThat(csv).contains("Sí");
        assertThat(csv).contains("No");

        ArgumentCaptor<AttendanceExportAudit> captor = ArgumentCaptor.forClass(AttendanceExportAudit.class);
        verify(auditRepository).save(captor.capture());
        assertThat(captor.getValue().getCourseCohortId()).isEqualTo(cohortId);
        assertThat(captor.getValue().getCreatedUser()).isEqualTo(userId);
    }

    @Test
    void exportFallsBackToDefaultAbsentNameWhenNoAbsentCodeFound() {
        CohortMembership writerMembership = new CohortMembership(
                cohortId, ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole.PROFESSOR, true, true);
        when(accessService.requireRead(cohortId)).thenReturn(writerMembership);
        when(accessService.currentUserId()).thenReturn(userId);

        SettingsWithStatuses settings = new SettingsWithStatuses(null, List.of());
        when(settingsService.load(cohortId)).thenReturn(settings);

        ClassSession session = new ClassSession();
        session.setId(UUID.randomUUID());
        session.setClassDate(LocalDate.of(2026, 4, 1));
        session.setLabel("Clase Extra\nCon Salto");

        RosterStudent s = new RosterStudent(UUID.randomUUID(), "@FormulaUser", "\tTabUser\r", null);
        StudentMetrics m = new StudentMetrics(BigDecimal.valueOf(2), BigDecimal.valueOf(50), false);
        StudentHistory h = new StudentHistory(s, Map.of(), Map.of(), Map.of(), m, null);

        when(historyService.getHistory(cohortId)).thenReturn(new History(List.of(session), List.of(h), 1, BigDecimal.valueOf(50), 0));

        byte[] result = exportService.export(cohortId);
        String csv = new String(result, StandardCharsets.UTF_8);

        assertThat(csv).contains("Ausente");
        assertThat(csv).contains("Clase Extra\nCon Salto");
        assertThat(csv).contains("'@FormulaUser");
        verify(auditRepository).save(any(AttendanceExportAudit.class));
    }
}

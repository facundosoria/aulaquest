package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceAlert;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.NetworkZone;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceAlertService.VisibleAlert;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceAlertService.VisibleAlerts;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService.Live;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService.QrToken;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceQrClassService.ResolveAction;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttendanceQrClassServiceTest {

    @Mock
    private ClassSessionRepository classRepository;

    @Mock
    private AttendanceRecordRepository recordRepository;

    @Mock
    private AttendanceAlertService alertService;

    @Mock
    private AttendanceAccessService accessService;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private CohortParticipantRepository participantRepository;

    @Mock
    private QrTokenService tokenService;

    private AttendanceQrClassService service;

    private final UUID classId = UUID.randomUUID();
    private final UUID cohortId = UUID.randomUUID();
    private final UUID professorId = UUID.randomUUID();
    private final UUID studentId = UUID.randomUUID();
    private ClassSession session;

    @BeforeEach
    void setUp() {
        service = new AttendanceQrClassService(
                classRepository, recordRepository, alertService,
                accessService, settingsService, participantRepository, tokenService);

        session = new ClassSession();
        session.setId(classId);
        session.setCourseCohortId(cohortId);
        session.setMethod(AttendanceMethod.QR);
        session.setStatus(AttendanceClassStatus.OPEN);
        session.setQrSecret("secret-bytes".getBytes());
    }

    @Test
    void currentTokenThrowsWhenNotQrClass() {
        session.setMethod(AttendanceMethod.MANUAL);
        when(accessService.loadForWrite(classId)).thenReturn(session);

        AttendanceRuleException ex = assertThrows(AttendanceRuleException.class,
                () -> service.currentToken(classId));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("NOT_A_QR_CLASS", ex.getCode());
    }

    @Test
    void currentTokenThrowsWhenClassClosed() {
        session.setStatus(AttendanceClassStatus.CLOSED);
        when(accessService.loadForWrite(classId)).thenReturn(session);

        AttendanceRuleException ex = assertThrows(AttendanceRuleException.class,
                () -> service.currentToken(classId));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("CLASS_CLOSED", ex.getCode());
    }

    @Test
    void currentTokenReturnsTokenAndRotationSeconds() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        when(settingsService.qrStepSeconds(cohortId)).thenReturn(15);
        when(tokenService.currentToken(session.getQrSecret(), 15)).thenReturn("TOKEN-123");
        when(tokenService.secondsUntilRotation(15)).thenReturn(7);

        QrToken token = service.currentToken(classId);
        assertNotNull(token);
        assertEquals("TOKEN-123", token.token());
        assertEquals(7, token.expiresInSeconds());
    }

    @Test
    void closeChangesStatusToClosedAndSaves() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        when(accessService.currentUserId()).thenReturn(professorId);
        when(classRepository.save(any(ClassSession.class))).thenAnswer(inv -> inv.getArgument(0));

        ClassSession closed = service.close(classId);
        assertEquals(AttendanceClassStatus.CLOSED, closed.getStatus());
        verify(classRepository).save(session);
    }

    @Test
    void reopenChangesStatusToOpenAndSaves() {
        session.setStatus(AttendanceClassStatus.CLOSED);
        when(accessService.loadForWrite(classId)).thenReturn(session);
        when(accessService.currentUserId()).thenReturn(professorId);
        when(classRepository.save(any(ClassSession.class))).thenAnswer(inv -> inv.getArgument(0));

        ClassSession reopened = service.reopen(classId);
        assertEquals(AttendanceClassStatus.OPEN, reopened.getStatus());
        verify(classRepository).save(session);
    }

    @Test
    void liveCalculatesPresentStudentsAndReturnsCountersAndAlerts() {
        when(accessService.loadForRead(classId)).thenReturn(session);

        UUID statusPresentId = UUID.randomUUID();
        AttendanceStatus presentStatus = new AttendanceStatus();
        presentStatus.setId(statusPresentId);
        presentStatus.setCode("PRESENT");
        presentStatus.setValue(BigDecimal.ONE);

        UUID statusAbsentId = UUID.randomUUID();
        AttendanceStatus absentStatus = new AttendanceStatus();
        absentStatus.setId(statusAbsentId);
        absentStatus.setCode("ABSENT");
        absentStatus.setValue(BigDecimal.ZERO);

        AttendanceSettings settings = new AttendanceSettings();
        when(settingsService.load(cohortId))
                .thenReturn(new SettingsWithStatuses(settings, List.of(presentStatus, absentStatus)));

        AttendanceRecord rec1 = new AttendanceRecord();
        rec1.setStatusId(statusPresentId);
        AttendanceRecord rec2 = new AttendanceRecord();
        rec2.setStatusId(statusAbsentId);
        when(recordRepository.findByClassSessionId(classId)).thenReturn(List.of(rec1, rec2));

        when(participantRepository.countAttendanceRoster(cohortId)).thenReturn(30L);

        AttendanceAlert alert = new AttendanceAlert();
        VisibleAlert visibleAlert = new VisibleAlert(alert, AttendanceAlertLevel.HIGH);
        when(alertService.readVisible(eq(classId), eq(settings), eq(AttendanceAlertLevel.HIGH), eq(NetworkZone.EXTERNAL)))
                .thenReturn(new VisibleAlerts(List.of(visibleAlert), 1));

        Live live = service.live(classId, AttendanceAlertLevel.HIGH, NetworkZone.EXTERNAL);
        assertNotNull(live);
        assertEquals(1, live.present());
        assertEquals(30L, live.total());
        assertEquals(AttendanceClassStatus.OPEN, live.classStatus());
        assertEquals(1, live.alerts().size());
        assertEquals(1, live.hiddenAlertsCount());
    }

    @Test
    void resolveThrowsNotFoundWhenAlertMissing() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        UUID alertId = UUID.randomUUID();
        when(alertService.find(classId, alertId)).thenReturn(Optional.empty());

        AttendanceRuleException ex = assertThrows(AttendanceRuleException.class,
                () -> service.resolve(classId, alertId, ResolveAction.CONFIRM_PRESENT, null));
        assertEquals(HttpStatus.NOT_FOUND, ex.getStatusCode());
        assertEquals("ALERT_NOT_FOUND", ex.getCode());
    }

    @Test
    void resolveThrowsConflictWhenAlertAlreadyResolved() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        UUID alertId = UUID.randomUUID();
        AttendanceAlert alert = new AttendanceAlert();
        alert.setResolved(true);
        when(alertService.find(classId, alertId)).thenReturn(Optional.of(alert));

        AttendanceRuleException ex = assertThrows(AttendanceRuleException.class,
                () -> service.resolve(classId, alertId, ResolveAction.CONFIRM_PRESENT, null));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("ALERT_ALREADY_RESOLVED", ex.getCode());
    }

    @Test
    void resolveConfirmPresentMarksResolved() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        when(accessService.currentUserId()).thenReturn(professorId);
        UUID alertId = UUID.randomUUID();
        AttendanceAlert alert = new AttendanceAlert();
        alert.setResolved(false);
        when(alertService.find(classId, alertId)).thenReturn(Optional.of(alert));

        service.resolve(classId, alertId, ResolveAction.CONFIRM_PRESENT, null);
        verify(alertService).markResolved(alert, professorId);
    }

    @Test
    void resolveSetAbsentThrowsBadRequestWhenStudentNotInAlert() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        UUID alertId = UUID.randomUUID();
        AttendanceAlert alert = new AttendanceAlert();
        alert.setStudentId(studentId);
        alert.setRelatedStudentId(UUID.randomUUID());
        when(alertService.find(classId, alertId)).thenReturn(Optional.of(alert));

        UUID unrelatedStudent = UUID.randomUUID();
        AttendanceRuleException ex = assertThrows(AttendanceRuleException.class,
                () -> service.resolve(classId, alertId, ResolveAction.SET_ABSENT, unrelatedStudent));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertEquals("STUDENT_NOT_IN_ALERT", ex.getCode());
    }

    @Test
    void resolveSetAbsentUpdatesExistingRecord() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        when(accessService.currentUserId()).thenReturn(professorId);
        UUID alertId = UUID.randomUUID();
        AttendanceAlert alert = new AttendanceAlert();
        alert.setStudentId(studentId);
        when(alertService.find(classId, alertId)).thenReturn(Optional.of(alert));

        UUID absentStatusId = UUID.randomUUID();
        AttendanceStatus absentStatus = new AttendanceStatus();
        absentStatus.setId(absentStatusId);
        absentStatus.setCode("ABSENT");
        AttendanceSettings settings = new AttendanceSettings();
        when(settingsService.load(cohortId)).thenReturn(new SettingsWithStatuses(settings, List.of(absentStatus)));

        AttendanceRecord record = new AttendanceRecord();
        record.setClassSessionId(classId);
        record.setStudentId(studentId);
        record.setStatusId(UUID.randomUUID());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.of(record));

        service.resolve(classId, alertId, ResolveAction.SET_ABSENT, studentId);

        assertEquals(absentStatusId, record.getStatusId());
        verify(recordRepository).save(record);
        verify(alertService).markResolved(alert, professorId);
    }

    @Test
    void resolveSetAbsentCreatesNewRecordWhenNotPresent() {
        when(accessService.loadForWrite(classId)).thenReturn(session);
        when(accessService.currentUserId()).thenReturn(professorId);
        UUID alertId = UUID.randomUUID();
        AttendanceAlert alert = new AttendanceAlert();
        alert.setStudentId(studentId);
        when(alertService.find(classId, alertId)).thenReturn(Optional.of(alert));

        UUID absentStatusId = UUID.randomUUID();
        AttendanceStatus absentStatus = new AttendanceStatus();
        absentStatus.setId(absentStatusId);
        absentStatus.setCode("ABSENT");
        AttendanceSettings settings = new AttendanceSettings();
        when(settingsService.load(cohortId)).thenReturn(new SettingsWithStatuses(settings, List.of(absentStatus)));

        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.empty());

        service.resolve(classId, alertId, ResolveAction.SET_ABSENT, null);

        ArgumentCaptor<AttendanceRecord> captor = ArgumentCaptor.forClass(AttendanceRecord.class);
        verify(recordRepository).save(captor.capture());
        AttendanceRecord saved = captor.getValue();
        assertEquals(classId, saved.getClassSessionId());
        assertEquals(studentId, saved.getStudentId());
        assertEquals(absentStatusId, saved.getStatusId());
        verify(alertService).markResolved(alert, professorId);
    }
}

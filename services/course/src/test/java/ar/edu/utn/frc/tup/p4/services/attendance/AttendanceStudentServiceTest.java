package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.clients.UsersDeviceSignalsClient;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMarkedBy;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentService.Claim;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentService.Device;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceTicketService.Ticket;
import ar.edu.utn.frc.tup.p4.services.attendance.network.ClientIpResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Student side of a QR class: the claim/confirm split, the idempotency of a confirmation and the
 * rule that suspicion alerts never turn into an error for the student.
 */
@ExtendWith(MockitoExtension.class)
class AttendanceStudentServiceTest {

    @Mock
    private ClassSessionRepository classRepository;

    @Mock
    private AttendanceRecordRepository recordRepository;

    @Mock
    private AttendanceTicketService ticketService;

    @Mock
    private ClientIpResolver ipResolver;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private AttendanceAlertService alertService;

    @Mock
    private AttendanceAccessService accessService;

    @Mock
    private UsersDeviceSignalsClient deviceClient;

    @Mock
    private DeviceAlertRules deviceRules;

    @Mock
    private CohortParticipantRepository participantRepository;

    @Mock
    private TransactionTemplate transactions;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-06T12:00:00Z"), ZoneId.of("UTC"));

    private final UUID cohortId = UUID.randomUUID();

    private final UUID classId = UUID.randomUUID();

    private final UUID studentId = UUID.randomUUID();

    private final UUID presentId = UUID.randomUUID();

    private AttendanceStudentService service;

    private ClassSession session;

    private Ticket ticket;

    @BeforeEach
    void setUp() {
        service = new AttendanceStudentService(classRepository, recordRepository, ticketService, ipResolver,
                settingsService, alertService, accessService, deviceClient, deviceRules, participantRepository,
                transactions, clock);
        session = new ClassSession();
        session.setId(classId);
        session.setCourseCohortId(cohortId);
        session.setMethod(AttendanceMethod.QR);
        session.setStatus(AttendanceClassStatus.OPEN);
        session.setQrSecret(new byte[] {1, 2, 3});
        ticket = new Ticket(classId, clock.instant(), "10.0.0.1", clock.instant().plusSeconds(600), "nonce-1");
    }

    private AttendanceStatus present() {
        AttendanceStatus status = new AttendanceStatus();
        status.setId(presentId);
        status.setCode(AttendanceSettingsService.PRESENT_CODE);
        status.setValue(BigDecimal.ONE);
        return status;
    }

    private void stubTicketAndSession() {
        when(ticketService.verify("cookie")).thenReturn(Optional.of(ticket));
        when(classRepository.findById(classId)).thenReturn(Optional.of(session));
    }

    private void stubPresentStatus() {
        when(settingsService.load(cohortId))
                .thenReturn(new SettingsWithStatuses(new AttendanceSettings(), List.of(present())));
    }

    /** Runs the transaction callback inline, as the real template would inside a transaction. */
    @SuppressWarnings("unchecked")
    private void runTransactionsInline() {
        when(transactions.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<Object>) invocation.getArgument(0)).doInTransaction(null));
    }

    private AttendanceRecord recordWith(UUID statusId) {
        AttendanceRecord record = new AttendanceRecord();
        record.setStudentId(studentId);
        record.setClassSessionId(classId);
        record.setStatusId(statusId);
        return record;
    }

    private void assertRule(Runnable action, HttpStatus http, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(AttendanceRuleException.class, ex -> {
            assertThat(ex.getCode()).isEqualTo(code);
            assertThat(ex.getStatusCode()).isEqualTo(http);
        });
    }

    // ---- claim ----

    @Test
    void claim_validToken_issuesTicketWithoutRegisteringAnything() {
        when(classRepository.findById(classId)).thenReturn(Optional.of(session));
        when(settingsService.qrStepSeconds(cohortId)).thenReturn(4);
        when(ipResolver.resolveCurrent()).thenReturn(Optional.of("10.0.0.1"));
        when(ticketService.issueIfValid(classId, session.getQrSecret(), "tok", "10.0.0.1", 4))
                .thenReturn(Optional.of("signed"));

        assertThat(service.claim(classId, "tok")).isEqualTo("signed");

        verify(recordRepository, never()).save(any());
    }

    @Test
    void claim_manualClass_isTreatedAsExpiredToken() {
        session.setMethod(AttendanceMethod.MANUAL);
        when(classRepository.findById(classId)).thenReturn(Optional.of(session));

        assertRule(() -> service.claim(classId, "tok"), HttpStatus.BAD_REQUEST, "TOKEN_EXPIRED");
    }

    @Test
    void claim_inactiveClass_isTreatedAsExpiredToken() {
        session.setActive(false);
        when(classRepository.findById(classId)).thenReturn(Optional.of(session));

        assertRule(() -> service.claim(classId, "tok"), HttpStatus.BAD_REQUEST, "TOKEN_EXPIRED");
    }

    @Test
    void claim_rotatedToken_isExpired() {
        when(classRepository.findById(classId)).thenReturn(Optional.of(session));
        when(settingsService.qrStepSeconds(cohortId)).thenReturn(4);
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(ticketService.issueIfValid(eq(classId), any(), eq("old"), eq(null), anyInt()))
                .thenReturn(Optional.empty());

        assertRule(() -> service.claim(classId, "old"), HttpStatus.BAD_REQUEST, "TOKEN_EXPIRED");
    }

    @Test
    void claim_closedClassWithValidToken_isRejectedAsClosed() {
        session.setStatus(AttendanceClassStatus.CLOSED);
        when(classRepository.findById(classId)).thenReturn(Optional.of(session));
        when(settingsService.qrStepSeconds(cohortId)).thenReturn(4);
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(ticketService.issueIfValid(eq(classId), any(), eq("tok"), eq(null), anyInt()))
                .thenReturn(Optional.of("signed"));

        assertRule(() -> service.claim(classId, "tok"), HttpStatus.CONFLICT, "CLASS_CLOSED");
    }

    // ---- status ----

    @Test
    void status_invalidTicket_isRejected() {
        when(ticketService.verify("cookie")).thenReturn(Optional.empty());

        assertRule(() -> service.status(studentId, "cookie"), HttpStatus.BAD_REQUEST, "TICKET_INVALID");
    }

    @Test
    void status_reportsWhetherTheStudentIsAlreadyPresent() {
        stubTicketAndSession();
        stubPresentStatus();
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.of(recordWith(presentId)));

        Claim claim = service.status(studentId, "cookie");

        verify(accessService).requireEnabledStudent(cohortId, studentId);
        assertThat(claim.registered()).isTrue();
    }

    @Test
    void status_recordWithAnotherStatus_isNotRegisteredAsPresent() {
        stubTicketAndSession();
        stubPresentStatus();
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.of(recordWith(UUID.randomUUID())));

        assertThat(service.status(studentId, "cookie").registered()).isFalse();
    }

    // ---- confirm ----

    @Test
    void confirm_closedClass_isRejectedBeforeAuthorizingOrRegistering() {
        session.setStatus(AttendanceClassStatus.CLOSED);
        stubTicketAndSession();

        assertRule(() -> service.confirm(studentId, "cookie", Device.NONE), HttpStatus.CONFLICT, "CLASS_CLOSED");

        verify(accessService, never()).requireEnabledStudent(any(), any());
        verify(transactions, never()).execute(any());
    }

    @Test
    void confirm_firstScan_savesQrRecordMarkedByStudentAndRaisesNetworkAlerts() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.of("10.0.0.2"));
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());
        when(recordRepository.existsByClassSessionIdAndTicketNonce(classId, "nonce-1")).thenReturn(false);

        Claim claim = service.confirm(studentId, "cookie", null);

        ArgumentCaptor<AttendanceRecord> saved = ArgumentCaptor.forClass(AttendanceRecord.class);
        verify(recordRepository).save(saved.capture());
        AttendanceRecord record = saved.getValue();
        assertThat(record.getStatusId()).isEqualTo(presentId);
        assertThat(record.getMethod()).isEqualTo(AttendanceMethod.QR);
        assertThat(record.getMarkedBy()).isEqualTo(AttendanceMarkedBy.STUDENT);
        assertThat(record.getTicketNonce()).isEqualTo("nonce-1");
        assertThat(claim.registered()).isTrue();
        verify(alertService).raiseNetworkAlerts(session, studentId, "10.0.0.1", "10.0.0.2");
    }

    @Test
    void confirm_alreadyPresent_isIdempotentAndRaisesNoAlerts() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.of(recordWith(presentId)));

        Claim claim = service.confirm(studentId, "cookie", Device.NONE);

        assertThat(claim.registered()).isTrue();
        verify(recordRepository, never()).save(any());
        verify(alertService, never()).raiseNetworkAlerts(any(), any(), any(), any());
    }

    @Test
    void confirm_professorAlreadySetAnotherStatus_isAConflictThatDoesNotOverwriteIt() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.of(recordWith(UUID.randomUUID())));

        assertRule(() -> service.confirm(studentId, "cookie", Device.NONE),
                HttpStatus.CONFLICT, "ATTENDANCE_ALREADY_SET");
        verify(recordRepository, never()).save(any());
    }

    @Test
    void confirm_ticketNonceAlreadyUsedByAnotherStudent_isRejected() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());
        when(recordRepository.existsByClassSessionIdAndTicketNonce(classId, "nonce-1")).thenReturn(true);

        assertRule(() -> service.confirm(studentId, "cookie", Device.NONE),
                HttpStatus.CONFLICT, "TICKET_ALREADY_USED");
    }

    @Test
    void confirm_concurrentDuplicateOfTheSameStudent_countsAsNotCreatedWithoutAlerts() {
        stubTicketAndSession();
        stubPresentStatus();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(transactions.execute(any())).thenThrow(new DataIntegrityViolationException("unique"));
        // The winning transaction already stored the PRESENT record of this very student.
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId))
                .thenReturn(Optional.of(recordWith(presentId)));

        Claim claim = service.confirm(studentId, "cookie", Device.NONE);

        assertThat(claim.registered()).isTrue();
        verify(alertService, never()).raiseNetworkAlerts(any(), any(), any(), any());
    }

    @Test
    void confirm_uniqueViolationCausedByAnotherStudent_isTicketUsed() {
        stubTicketAndSession();
        stubPresentStatus();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(transactions.execute(any())).thenThrow(new DataIntegrityViolationException("unique"));
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());

        assertRule(() -> service.confirm(studentId, "cookie", Device.NONE),
                HttpStatus.CONFLICT, "TICKET_ALREADY_USED");
    }

    @Test
    void confirm_networkAlertFailure_neverRevertsTheAttendance() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());
        when(alertService.raiseNetworkAlerts(any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("db down"));

        Claim claim = service.confirm(studentId, "cookie", Device.NONE);

        assertThat(claim.registered()).isTrue();
    }

    @Test
    void confirm_withoutSessionId_skipsTheUsersServiceCall() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());

        service.confirm(studentId, "cookie", new Device("device-1", "  "));

        verify(deviceClient, never()).fetch(any());
    }

    @Test
    void confirm_withSessionId_asksUsersServiceExcludingTheConfirmingStudent() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        UUID otherQrStudent = UUID.randomUUID();
        AttendanceRecord otherQr = recordWith(presentId);
        otherQr.setStudentId(otherQrStudent);
        otherQr.setMarkedBy(AttendanceMarkedBy.STUDENT);
        otherQr.setMethod(AttendanceMethod.QR);
        AttendanceRecord manual = recordWith(presentId);
        manual.setStudentId(UUID.randomUUID());
        manual.setMarkedBy(AttendanceMarkedBy.PROFESSOR);
        manual.setMethod(AttendanceMethod.MANUAL);
        AttendanceRecord self = recordWith(presentId);
        self.setMarkedBy(AttendanceMarkedBy.STUDENT);
        self.setMethod(AttendanceMethod.QR);
        when(ipResolver.resolveCurrent()).thenReturn(Optional.of("10.0.0.2"));
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionId(classId)).thenReturn(List.of(otherQr, manual, self));
        when(participantRepository.findAttendanceRoster(cohortId)).thenReturn(List.of());
        DeviceSignalsResponseDto signals = new DeviceSignalsResponseDto(1, true, List.of(), List.of(), false, null);
        when(deviceClient.fetch(any(DeviceSignalsRequestDto.class))).thenReturn(Optional.of(signals));
        when(deviceRules.evaluate(eq(signals), eq(true), anyBoolean(), eq(clock.instant())))
                .thenReturn(List.of());

        service.confirm(studentId, "cookie", new Device("device-1", "session-1"));

        ArgumentCaptor<DeviceSignalsRequestDto> request = ArgumentCaptor.forClass(DeviceSignalsRequestDto.class);
        verify(deviceClient).fetch(request.capture());
        // Only QR confirmations made by other students count as "devices already used in this class".
        assertThat(request.getValue().toString()).contains(otherQrStudent.toString())
                .doesNotContain(manual.getStudentId().toString());
        verify(alertService).raiseDeviceAlerts(session, studentId, "10.0.0.2", List.of());
    }

    @Test
    void confirm_usersServiceDown_isSwallowed() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionId(classId)).thenReturn(List.of());
        when(participantRepository.findAttendanceRoster(cohortId)).thenReturn(List.of());
        when(deviceClient.fetch(any(DeviceSignalsRequestDto.class))).thenThrow(new IllegalStateException("503"));

        Claim claim = service.confirm(studentId, "cookie", new Device(null, "session-1"));

        assertThat(claim.registered()).isTrue();
        verify(alertService, never()).raiseDeviceAlerts(any(), any(), any(), any());
    }

    @Test
    void confirm_usersServiceWithoutAnswer_raisesNoDeviceAlerts() {
        stubTicketAndSession();
        stubPresentStatus();
        runTransactionsInline();
        when(ipResolver.resolveCurrent()).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionIdAndStudentId(classId, studentId)).thenReturn(Optional.empty());
        when(recordRepository.findByClassSessionId(classId)).thenReturn(List.of());
        when(participantRepository.findAttendanceRoster(cohortId)).thenReturn(List.of());
        when(deviceClient.fetch(any(DeviceSignalsRequestDto.class))).thenReturn(Optional.empty());

        service.confirm(studentId, "cookie", new Device(null, "session-1"));

        verify(alertService, never()).raiseDeviceAlerts(any(), any(), any(), any());
    }
}

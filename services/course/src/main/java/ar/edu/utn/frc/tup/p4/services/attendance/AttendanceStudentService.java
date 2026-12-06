package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.clients.UsersDeviceSignalsClient;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.external.DeviceSignalsResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMarkedBy;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.entities.CohortParticipantView;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceTicketService.Ticket;
import ar.edu.utn.frc.tup.p4.services.attendance.network.ClientIpResolver;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * The student side of a QR class. Scanning (claim) registers nothing; attendance is registered
 * only by {@link #confirm(UUID, String, Device)}.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class AttendanceStudentService {

    /** Logs the alerts that could not be raised. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttendanceStudentService.class);

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Records persistence. */
    private final AttendanceRecordRepository recordRepository;

    /** Tickets that survive the login. */
    private final AttendanceTicketService ticketService;

    /** Reads the address of the student. */
    private final ClientIpResolver ipResolver;

    /** Settings and statuses of the cohort. */
    private final AttendanceSettingsService settingsService;

    /** Suspicion alerts. */
    private final AttendanceAlertService alertService;

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Asks users-service about the device of the student. */
    private final UsersDeviceSignalsClient deviceClient;

    /** Decides which device alerts a confirmation raises. */
    private final DeviceAlertRules deviceRules;

    /** Students of a cohort, to know who counts as another student of it. */
    private final CohortParticipantRepository participantRepository;

    /** Keeps the write of a confirmation short, apart from the call to users-service. */
    private final TransactionTemplate transactions;

    /** Tells the current instant. */
    private final Clock clock;

    /**
     * Class of a ticket and whether the student is already registered in it.
     *
     * @param session the class
     * @param registered whether the student has a record
     */
    public record Claim(ClassSession session, boolean registered) {
    }

    /**
     * What the browser of the student says about itself when it confirms.
     *
     * @param deviceId device id cookie, null when the browser sent none
     * @param sessionId session of the student, from the gateway
     */
    public record Device(String deviceId, String sessionId) {

        /** A confirmation that carries no device information. */
        public static final Device NONE = new Device(null, null);
    }

    /**
     * Validates a scanned token and issues the ticket. It registers nothing.
     *
     * @param classId class in the QR
     * @param token token in the QR
     * @return the signed ticket value
     */
    @Transactional(readOnly = true)
    public String claim(UUID classId, String token) {
        ClassSession session = classRepository.findById(classId)
                .filter(found -> found.isActive() && found.getMethod() == AttendanceMethod.QR)
                .orElseThrow(this::tokenExpired);
        int stepSeconds = settingsService.qrStepSeconds(session.getCourseCohortId());
        String ticket = ticketService.issueIfValid(session.getId(), session.getQrSecret(), token,
                ipResolver.resolveCurrent().orElse(null), stepSeconds).orElseThrow(this::tokenExpired);
        requireOpen(session);
        return ticket;
    }

    /**
     * Class of the ticket, for the confirmation screen.
     *
     * @param studentId authenticated student
     * @param ticketValue ticket cookie
     * @return the class and whether the student is already registered
     */
    @Transactional(readOnly = true)
    public Claim status(UUID studentId, String ticketValue) {
        ClassSession session = sessionOf(verify(ticketValue));
        accessService.requireEnabledStudent(session.getCourseCohortId(), studentId);
        return new Claim(session, isPresent(session, studentId));
    }

    /**
     * Registers PRESENT for the student; idempotent. Suspicion signals only raise alerts.
     *
     * <p>The alerts are raised after the record is committed. The device alerts need a call to
     * users-service, so a slow or unavailable
     * users-service never holds a database connection and never stops a student.
     *
     * @param studentId authenticated student
     * @param ticketValue ticket cookie
     * @param device what the browser says about itself
     * @return the class, always registered
     */
    public Claim confirm(UUID studentId, String ticketValue, Device device) {
        Ticket ticket = verify(ticketValue);
        ClassSession session = sessionOf(ticket);
        requireOpen(session);
        accessService.requireEnabledStudent(session.getCourseCohortId(), studentId);

        String confirmIp = ipResolver.resolveCurrent().orElse(null);
        boolean created = registerOnce(session, studentId, ticket);
        if (created) {
            raiseNetworkAlerts(session, studentId, ticket, confirmIp);
            raiseDeviceAlerts(session, studentId, confirmIp, device == null ? Device.NONE : device);
        }
        return new Claim(session, true);
    }

    private boolean registerOnce(ClassSession session, UUID studentId, Ticket ticket) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status -> register(session, studentId, ticket)));
        } catch (DataIntegrityViolationException duplicate) {
            return confirmedByThisStudent(session, studentId);
        }
    }

    // Same student confirming twice at once is registered; otherwise another student took the ticket.
    private boolean confirmedByThisStudent(ClassSession session, UUID studentId) {
        if (isPresent(session, studentId)) {
            return false;
        }
        throw ticketUsed();
    }

    private boolean register(ClassSession session, UUID studentId, Ticket ticket) {
        AttendanceStatus present = presentStatus(session);
        AttendanceRecord existing = recordRepository
                .findByClassSessionIdAndStudentId(session.getId(), studentId).orElse(null);
        if (existing != null) {
            if (present.getId().equals(existing.getStatusId())) {
                return false;
            }
            // The professor already decided something else for this student: the scan must not hide it.
            throw new AttendanceRuleException(HttpStatus.CONFLICT, "ATTENDANCE_ALREADY_SET",
                    "The professor already set your attendance; ask them to change it");
        }
        if (recordRepository.existsByClassSessionIdAndTicketNonce(session.getId(), ticket.nonce())) {
            throw ticketUsed();
        }
        AttendanceRecord record = new AttendanceRecord();
        record.setClassSessionId(session.getId());
        record.setStudentId(studentId);
        record.setStatusId(present.getId());
        record.setMethod(AttendanceMethod.QR);
        record.setMarkedBy(AttendanceMarkedBy.STUDENT);
        record.setTicketNonce(ticket.nonce());
        record.markCreatedBy(studentId);
        recordRepository.save(record);
        return true;
    }

    /**
     * Stores the network alerts after the record is committed. Best effort, as the device alerts: a
     * failure here is logged and never reverts the attendance of the student.
     *
     * @param session the class
     * @param studentId the student who confirmed
     * @param ticket scan ticket
     * @param confirmIp address the confirmation came from
     */
    private void raiseNetworkAlerts(ClassSession session, UUID studentId, Ticket ticket, String confirmIp) {
        try {
            alertService.raiseNetworkAlerts(session, studentId, ticket.claimIp(), confirmIp);
        } catch (RuntimeException ex) {
            LOGGER.warn("The network alerts of class {} could not be raised", session.getId(), ex);
        }
    }
    /**
     * Asks users-service about the device and stores the alerts that apply. Best effort: the
     * alerts only warn the professor, so whatever fails here is logged and forgotten.
     *
     * @param session the class
     * @param studentId the student who confirmed
     * @param confirmIp address the confirmation came from
     * @param device what the browser says about itself
     */
    private void raiseDeviceAlerts(ClassSession session, UUID studentId, String confirmIp, Device device) {
        if (device.sessionId() == null || device.sessionId().isBlank()) {
            return;
        }
        try {
            askAndRaise(session, studentId, confirmIp, device);
        } catch (RuntimeException ex) {
            // The record is already saved: a failure here must not turn into an error for the student.
            LOGGER.warn("The device alerts of class {} could not be raised", session.getId(), ex);
        }
    }

    private void askAndRaise(ClassSession session, UUID studentId, String confirmIp, Device device) {
        List<UUID> confirmedByStudents = recordRepository.findByClassSessionId(session.getId()).stream()
                .filter(other -> other.getMarkedBy() == AttendanceMarkedBy.STUDENT
                        && other.getMethod() == AttendanceMethod.QR
                        && !studentId.equals(other.getStudentId()))
                .map(AttendanceRecord::getStudentId).toList();
        List<UUID> cohortStudents = participantRepository.findAttendanceRoster(session.getCourseCohortId()).stream()
                .map(CohortParticipantView::getUserId).toList();
        DeviceSignalsResponseDto signals = deviceClient.fetch(new DeviceSignalsRequestDto(
                studentId, device.deviceId(), device.sessionId(), confirmedByStudents, cohortStudents)).orElse(null);
        if (signals == null) {
            return;
        }
        alertService.raiseDeviceAlerts(session, studentId, confirmIp, deviceRules.evaluate(signals,
                device.deviceId() != null, signals.deviceUsedByCohortStudent(), clock.instant()));
    }

    private AttendanceStatus presentStatus(ClassSession session) {
        return settingsService.load(session.getCourseCohortId()).statuses().stream()
                .filter(status -> AttendanceSettingsService.PRESENT_CODE.equals(status.getCode()))
                .findFirst().orElseThrow();
    }

    private boolean isPresent(ClassSession session, UUID studentId) {
        UUID presentId = presentStatus(session).getId();
        return recordRepository.findByClassSessionIdAndStudentId(session.getId(), studentId)
                .filter(record -> presentId.equals(record.getStatusId())).isPresent();
    }

    private Ticket verify(String ticketValue) {
        return ticketService.verify(ticketValue).orElseThrow(() -> new AttendanceRuleException(
                HttpStatus.BAD_REQUEST, "TICKET_INVALID", "The scan expired; scan the QR again"));
    }

    private ClassSession sessionOf(Ticket ticket) {
        return classRepository.findById(ticket.classId())
                .filter(found -> found.isActive() && found.getMethod() == AttendanceMethod.QR)
                .orElseThrow(() -> new AttendanceRuleException(HttpStatus.BAD_REQUEST, "TICKET_INVALID",
                        "The scan expired; scan the QR again"));
    }

    private AttendanceRuleException ticketUsed() {
        return new AttendanceRuleException(HttpStatus.CONFLICT, "TICKET_ALREADY_USED",
                "This scan was already used by another student; scan the QR again");
    }

    private AttendanceRuleException tokenExpired() {
        return new AttendanceRuleException(HttpStatus.BAD_REQUEST, "TOKEN_EXPIRED", "The code expired");
    }

    private void requireOpen(ClassSession session) {
        if (session.getStatus() != AttendanceClassStatus.OPEN) {
            throw new AttendanceRuleException(HttpStatus.CONFLICT, "CLASS_CLOSED", "The class is closed");
        }
    }
}

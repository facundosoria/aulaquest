package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceAlert;
import ar.edu.utn.frc.tup.p4.entities.AttendanceAlertLevel;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMarkedBy;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.entities.NetworkZone;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceAlertService.VisibleAlert;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceAlertService.VisibleAlerts;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** What the professor does with a QR class: project the code, close it, watch it and review alerts. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceQrClassService {

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Records persistence. */
    private final AttendanceRecordRepository recordRepository;

    /** Reads alerts honouring the visibility settings. */
    private final AttendanceAlertService alertService;

    /** Authorization of the module. */
    private final AttendanceAccessService accessService;

    /** Settings and statuses of the cohort. */
    private final AttendanceSettingsService settingsService;

    /** Roster counts. */
    private final CohortParticipantRepository participantRepository;

    /** Rotating tokens. */
    private final QrTokenService tokenService;

    /** Current token and how long it lasts.
     *
     * @param token the token
     * @param expiresInSeconds seconds before it rotates
     */
    public record QrToken(String token, int expiresInSeconds) {
    }

    /**
     * Live state of a QR class.
     *
     * @param present students whose status counts as attendance
     * @param total students of the roster
     * @param classStatus whether the class is open
     * @param records current records
     * @param alerts unresolved alerts the settings allow to see
     * @param hiddenAlertsCount unresolved alerts the settings hide
     */
    public record Live(int present, long total, AttendanceClassStatus classStatus,
                       List<AttendanceRecord> records, List<VisibleAlert> alerts, int hiddenAlertsCount) {
    }

    /** What the professor decided about an alert. */
    public enum ResolveAction {
        /** The student stays as registered. */
        CONFIRM_PRESENT,
        /** The student is set absent. */
        SET_ABSENT
    }

    /**
     * Creates the service.
     *
     * @param classes classes persistence
     * @param records records persistence
     * @param alertReader reads alerts honouring visibility
     * @param access authorization of the module
     * @param settings settings and statuses service
     * @param participants roster counts
     * @param tokens rotating tokens
     */
    public AttendanceQrClassService(ClassSessionRepository classes, AttendanceRecordRepository records,
                                    AttendanceAlertService alertReader,
                                    AttendanceAccessService access, AttendanceSettingsService settings,
                                    CohortParticipantRepository participants, QrTokenService tokens) {
        this.classRepository = classes;
        this.recordRepository = records;
        this.alertService = alertReader;
        this.accessService = access;
        this.settingsService = settings;
        this.participantRepository = participants;
        this.tokenService = tokens;
    }

    /**
     * Current QR token of an open QR class.
     *
     * @param classId class identifier
     * @return token and seconds before it rotates
     */
    @Transactional(readOnly = true)
    public QrToken currentToken(UUID classId) {
        ClassSession session = accessService.loadForWrite(classId);
        requireQr(session);
        requireOpen(session);
        int step = settingsService.qrStepSeconds(session.getCourseCohortId());
        return new QrToken(tokenService.currentToken(session.getQrSecret(), step),
                tokenService.secondsUntilRotation(step));
    }

    /**
     * Closes a QR class: claims and confirmations stop being accepted.
     *
     * @param classId class identifier
     * @return the class
     */
    @Transactional
    public ClassSession close(UUID classId) {
        ClassSession closed = changeStatus(classId, AttendanceClassStatus.CLOSED);
        // A closed QR class starts to count, so every student without a mark gains an absence.
        settingsService.requestAbsenceAlertCheck(closed.getCourseCohortId());
        return closed;
    }

    /**
     * Reopens a closed QR class.
     *
     * @param classId class identifier
     * @return the class
     */
    @Transactional
    public ClassSession reopen(UUID classId) {
        return changeStatus(classId, AttendanceClassStatus.OPEN);
    }

    /**
     * Live state of a QR class.
     *
     * @param classId class identifier
     * @param level optional alert level filter
     * @param zone optional alert network filter
     * @return counters, records and alerts
     */
    @Transactional(readOnly = true)
    public Live live(UUID classId, AttendanceAlertLevel level, NetworkZone zone) {
        ClassSession session = accessService.loadForRead(classId);
        SettingsWithStatuses config = settingsService.load(session.getCourseCohortId());
        Map<UUID, AttendanceStatus> statuses = config.statuses().stream()
                .collect(Collectors.toMap(AttendanceStatus::getId, Function.identity()));
        List<AttendanceRecord> records = recordRepository.findByClassSessionId(classId);
        int present = (int) records.stream()
                .filter(record -> statuses.containsKey(record.getStatusId())
                        && statuses.get(record.getStatusId()).getValue().signum() > 0)
                .count();
        VisibleAlerts alerts = alertService.readVisible(classId, config.settings(), level, zone);
        return new Live(present, participantRepository.countAttendanceRoster(session.getCourseCohortId()),
                session.getStatus(), records, alerts.visible(), alerts.hiddenCount());
    }

    /**
     * Reviews an alert.
     *
     * @param classId class identifier
     * @param alertId alert identifier
     * @param action what the professor decided
     * @param studentId student to set absent, defaults to the main one of the alert
     */
    @Transactional
    public void resolve(UUID classId, UUID alertId, ResolveAction action, UUID studentId) {
        ClassSession session = accessService.loadForWrite(classId);
        AttendanceAlert alert = alertService.find(classId, alertId)
                .orElseThrow(() -> new AttendanceRuleException(HttpStatus.NOT_FOUND, "ALERT_NOT_FOUND",
                        "Alert not found"));
        if (alert.isResolved()) {
            throw new AttendanceRuleException(HttpStatus.CONFLICT, "ALERT_ALREADY_RESOLVED",
                    "The alert was already reviewed");
        }
        UUID userId = accessService.currentUserId();
        if (action == ResolveAction.SET_ABSENT) {
            UUID target = studentId == null ? alert.getStudentId() : studentId;
            if (!target.equals(alert.getStudentId()) && !target.equals(alert.getRelatedStudentId())) {
                throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "STUDENT_NOT_IN_ALERT",
                        "The student is not involved in the alert");
            }
            setAbsent(session, target, userId);
            settingsService.requestAbsenceAlertCheck(session.getCourseCohortId());
        }
        alertService.markResolved(alert, userId);
    }

    private void setAbsent(ClassSession session, UUID studentId, UUID userId) {
        AttendanceStatus absent = settingsService.load(session.getCourseCohortId()).statuses().stream()
                .filter(status -> AttendanceSettingsService.ABSENT_CODE.equals(status.getCode()))
                .findFirst().orElseThrow();
        AttendanceRecord record = recordRepository.findByClassSessionIdAndStudentId(session.getId(), studentId)
                .orElseGet(() -> newRecord(session, studentId, userId));
        record.setStatusId(absent.getId());
        record.setMarkedBy(AttendanceMarkedBy.PROFESSOR);
        record.markUpdatedBy(userId);
        recordRepository.save(record);
    }

    private AttendanceRecord newRecord(ClassSession session, UUID studentId, UUID userId) {
        AttendanceRecord record = new AttendanceRecord();
        record.setClassSessionId(session.getId());
        record.setStudentId(studentId);
        record.setMethod(session.getMethod());
        record.markCreatedBy(userId);
        return record;
    }

    private ClassSession changeStatus(UUID classId, AttendanceClassStatus status) {
        ClassSession session = accessService.loadForWrite(classId);
        // An exit class is closed and reopened like a QR class; only QR classes have a code.
        if (!session.getMethod().collectsMarksWhileOpen()) {
            requireQr(session);
        }
        session.setStatus(status);
        session.markUpdatedBy(accessService.currentUserId());
        return classRepository.save(session);
    }

    private void requireQr(ClassSession session) {
        if (session.getMethod() != AttendanceMethod.QR) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "NOT_A_QR_CLASS",
                    "Only QR classes have a code");
        }
    }

    private void requireOpen(ClassSession session) {
        if (session.getStatus() != AttendanceClassStatus.OPEN) {
            throw new AttendanceRuleException(HttpStatus.CONFLICT, "CLASS_CLOSED", "The class is closed");
        }
    }
}

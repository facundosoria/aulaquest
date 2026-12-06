package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceRecord;
import ar.edu.utn.frc.tup.p4.entities.AttendanceSettings;
import ar.edu.utn.frc.tup.p4.entities.AttendanceStatus;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CohortParticipantRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.Threshold;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSettingsService.SettingsWithStatuses;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Attendance of one student in a date range, for other services (the weekly summary of the
 * student health screen). It uses the formulas of {@link AttendanceMetrics}, so the numbers
 * match the history the professors see.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttendanceSummaryService {

    /** Classes persistence. */
    private final ClassSessionRepository classRepository;

    /** Records persistence. */
    private final AttendanceRecordRepository recordRepository;

    /** Roster checks: only students enabled in the course have attendance. */
    private final CohortParticipantRepository participantRepository;

    /** Settings and statuses of the cohort. */
    private final AttendanceSettingsService settingsService;

    /** Metric formulas. */
    private final AttendanceMetrics metrics;

    /** Cohort lookups, limited to the organization of the request. */
    private final CourseCohortRepository cohortRepository;

    /**
     * Creates the service.
     *
     * @param classes classes persistence
     * @param records records persistence
     * @param participants roster checks
     * @param settings settings and statuses service
     * @param attendanceMetrics metric formulas
     * @param cohorts cohort lookups limited to the request organization
     */
    public AttendanceSummaryService(ClassSessionRepository classes,
                                    AttendanceRecordRepository records,
                                    CohortParticipantRepository participants,
                                    AttendanceSettingsService settings,
                                    AttendanceMetrics attendanceMetrics,
                                    CourseCohortRepository cohorts) {
        this.classRepository = classes;
        this.recordRepository = records;
        this.participantRepository = participants;
        this.settingsService = settings;
        this.metrics = attendanceMetrics;
        this.cohortRepository = cohorts;
    }

    /**
     * Attendance of a student between two class dates.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId student user identifier
     * @param from first class date, included
     * @param to last class date, included
     * @param present sum of the status values the student got in the counted classes
     * @param total classes of the range that count in the metrics
     * @param attendancePercent present over total as a percentage, null without counted classes
     */
    public record StudentSummary(UUID courseCohortId, UUID studentId, LocalDate from, LocalDate to,
                                 BigDecimal present, int total, BigDecimal attendancePercent) {
    }

    /**
     * Summarizes the attendance of a student between two class dates, both included. A QR class
     * still taking attendance is left out, as in the absence alerts: nobody is absent from a class
     * that is still open.
     *
     * @param courseCohortId Course Cohort identifier
     * @param studentId student user identifier
     * @param from first class date, included
     * @param to last class date, included
     * @return present, total and percentage of the range
     */
    @Transactional
    public StudentSummary summarize(UUID courseCohortId, UUID studentId, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE",
                    "The end of the range is before its start");
        }
        // A cohort of another organization answers like a student who is not in its roster.
        if (!participantRepository.existsAttendanceStudent(courseCohortId, studentId)
                || !cohortRepository.existsByIdAndActiveTrue(courseCohortId)) {
            throw new AttendanceRuleException(HttpStatus.NOT_FOUND, "NOT_IN_ROSTER",
                    "The student is not enabled in this course");
        }

        List<UUID> countedIds = classRepository.findByCourseCohortIdAndClassDateBetween(courseCohortId, from, to)
                .stream()
                .filter(session -> !session.getMethod().collectsMarksWhileOpen()
                        || session.getStatus() != AttendanceClassStatus.OPEN)
                .map(ClassSession::getId)
                .toList();
        if (countedIds.isEmpty()) {
            // No classes, no settings to read: the read never creates the defaults of the cohort.
            return new StudentSummary(courseCohortId, studentId, from, to, BigDecimal.ZERO, 0, null);
        }

        SettingsWithStatuses config = settingsService.load(courseCohortId);
        Map<UUID, BigDecimal> valueByStatus = config.statuses().stream()
                .collect(Collectors.toMap(AttendanceStatus::getId, AttendanceStatus::getValue));
        BigDecimal present = recordRepository.findByClassSessionIdInAndStudentId(countedIds, studentId).stream()
                .map(AttendanceRecord::getStatusId)
                .map(statusId -> valueByStatus.getOrDefault(statusId, BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        AttendanceSettings settings = config.settings();
        Threshold threshold = new Threshold(settings.getAbsenceThresholdType(),
                settings.getAbsenceThresholdCount(), settings.getAbsenceThresholdPercent());
        BigDecimal percent = metrics.evaluate(countedIds.size(), present, threshold).attendancePercent();
        return new StudentSummary(courseCohortId, studentId, from, to, present, countedIds.size(), percent);
    }
}

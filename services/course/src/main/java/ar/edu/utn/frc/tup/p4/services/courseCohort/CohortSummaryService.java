package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.AbsenceThresholdType;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRuleException;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceMetrics.Threshold;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceTodayService;
import ar.edu.utn.frc.tup.p4.services.courseParameter.MinimumSampleThreshold;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationPanelService;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationSummaryResult;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Counters of the dashboards: one cohort for its staff, and every cohort for
 * the platform. Only totals leave this service, never a name or a date of a
 * person, so the dashboard does not have to page the students to count them.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CohortSummaryService {

    /** Full attendance, to turn the absence percent into the attendance a student needs. */
    private static final int FULL_PERCENT = 100;

    /** Resolves the caller's membership in a cohort. */
    private final CohortMembershipResolver membershipResolver;

    /** Course Cohort persistence access. */
    private final CourseCohortRepository cohortRepository;

    /** Enrollment persistence access. */
    private final EnrollmentRepository enrollmentRepository;

    /** Group persistence access. */
    private final CohortGroupRepository groupRepository;

    /** Professor assignment persistence access. */
    private final CourseCohortProfessorRepository professorRepository;

    /** Counters of the invitations. */
    private final InvitationPanelService invitationPanelService;

    /** Totals of the attendance. */
    private final AttendanceHistoryService attendanceHistoryService;

    /** Minimum group an average needs (PAR-18). */
    private final MinimumSampleThreshold minimumSample;

    /** Whether the attendance of today was taken. */
    private final AttendanceTodayService attendanceToday;

    /**
     * Creates the summary service.
     * @param memberships resolves the caller's membership
     * @param cohorts Course Cohort persistence access
     * @param enrollments enrollment persistence access
     * @param groups group persistence access
     * @param professors professor assignment persistence access
     * @param invitations counters of the invitations
     * @param attendance totals of the attendance
     * @param threshold minimum group an average needs
     * @param today whether the attendance of today was taken
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public CohortSummaryService(CohortMembershipResolver memberships, CourseCohortRepository cohorts,
                                EnrollmentRepository enrollments, CohortGroupRepository groups,
                                CourseCohortProfessorRepository professors, InvitationPanelService invitations,
                                AttendanceHistoryService attendance, MinimumSampleThreshold threshold,
                                AttendanceTodayService today) {
        this.membershipResolver = memberships;
        this.cohortRepository = cohorts;
        this.enrollmentRepository = enrollments;
        this.groupRepository = groups;
        this.professorRepository = professors;
        this.invitationPanelService = invitations;
        this.attendanceHistoryService = attendance;
        this.minimumSample = threshold;
        this.attendanceToday = today;
    }

    /** Whether the numbers of a block can be read. */
    public enum DataStatus {
        /** The numbers are there. */
        OK,
        /** Nothing to count yet. */
        NO_DATA,
        /** Too few students to show an average without identifying them. */
        INSUFFICIENT_SAMPLE
    }

    /**
     * Enrollments counted per status.
     * @param total active enrollments, the sum of the statuses
     * @param byStatus active enrollments per status, zero when none
     * @param withdrawn withdrawn enrollments, not part of the total
     */
    public record EnrollmentCounts(long total, Map<EnrollmentStatus, Long> byStatus, long withdrawn) {
    }

    /**
     * Attendance of a cohort.
     * @param status NO_DATA without classes, INSUFFICIENT_SAMPLE below PAR-18
     * @param classesGiven classes counted in the percent
     * @param averagePercent mean attendance, null unless the status is OK
     * @param flaggedStudents students that reached the absence threshold
     * @param minimumPercent attendance a student needs, 100 minus the absence
     *                       percent; null when the threshold counts absences
     * @param maxAbsences absences that flag a student; null when the threshold
     *                    is a percent
     * @param takenToday true when a class was created today, false when today is
     *                   a class day without one, null when there is no class today
     */
    public record AttendanceTotals(DataStatus status, int classesGiven, BigDecimal averagePercent,
                                   int flaggedStudents, Integer minimumPercent, Integer maxAbsences,
                                   Boolean takenToday) {
    }

    /**
     * Summary of one cohort.
     * @param cohortId Course Cohort identifier
     * @param cohortStatus lifecycle status of the cohort
     * @param status NO_DATA while the cohort has no students nor invitations
     * @param enrollments enrollments per status
     * @param invitations the same counters as the invitations summary
     * @param groups active groups
     * @param professors professors with an active assignment
     * @param attendance attendance totals
     * @param generatedAt moment the numbers were read
     */
    public record CohortSummary(UUID cohortId, CohortStatus cohortStatus, DataStatus status,
                                EnrollmentCounts enrollments, InvitationSummaryResult invitations,
                                long groups, long professors, AttendanceTotals attendance, Instant generatedAt) {
    }

    /**
     * Summary of every cohort.
     * @param status NO_DATA while there is no cohort
     * @param cohortsTotal non-deleted cohorts
     * @param cohortsByStatus non-deleted cohorts per lifecycle status
     * @param enrollments enrollments of those cohorts per status
     * @param professors distinct professors with an active assignment
     * @param generatedAt moment the numbers were read
     */
    public record GlobalSummary(DataStatus status, long cohortsTotal, Map<CohortStatus, Long> cohortsByStatus,
                                EnrollmentCounts enrollments, long professors, Instant generatedAt) {
    }

    /**
     * Summarizes one cohort. A platform ADMIN reads any cohort, a GESTOR too,
     * and a professor only the cohorts where it holds a write assignment, the
     * same people who see the invitations summary. A missing cohort raises the
     * same 403 as a lack of access, so its existence is never leaked.
     * @param courseCohortId Course Cohort identifier
     * @param from first class date, included; both dates must be supplied or omitted
     * @param to last class date, included
     * @return counters of the cohort
     */
    @Transactional
    public CohortSummary summarize(UUID courseCohortId, LocalDate from, LocalDate to) {
        ensureCanRead(courseCohortId);
        if ((from == null) != (to == null)) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE",
                    "Both from and to dates are required to filter by period");
        }
        if (from != null && to.isBefore(from)) {
            throw new AttendanceRuleException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE",
                    "The end of the range is before its start");
        }
        CourseCohort cohort = cohortRepository.findByIdAndActiveTrue(courseCohortId)
                .orElseThrow(CohortSummaryService::forbidden);
        EnrollmentCounts enrollments = enrollmentCounts(
                enrollmentRepository.countActiveByStatus(courseCohortId),
                enrollmentRepository.countWithdrawn(courseCohortId));
        InvitationSummaryResult invitations = invitationPanelService.loadSummary(courseCohortId);
        boolean empty = enrollments.total() == 0 && enrollments.withdrawn() == 0 && invitations.total() == 0;
        return new CohortSummary(cohort.getId(), cohort.getStatus(), empty ? DataStatus.NO_DATA : DataStatus.OK,
                enrollments, invitations,
                groupRepository.countByCourseCohortIdAndActiveTrue(courseCohortId),
                professorRepository.countActiveProfessors(courseCohortId),
                attendance(cohort, from, to), Instant.now());
    }

    /**
     * Summarizes every non-deleted cohort, with no cohort or person named.
     * Only a platform ADMIN or a GESTOR may call it; the controller checks it.
     * @return counters of the platform
     */
    @Transactional(readOnly = true)
    public GlobalSummary summarizeAll() {
        Map<CohortStatus, Long> cohorts = zeroed(CohortStatus.class);
        for (Object[] row : cohortRepository.countActiveByStatus()) {
            cohorts.put((CohortStatus) row[0], (Long) row[1]);
        }
        long total = cohorts.values().stream().mapToLong(Long::longValue).sum();
        return new GlobalSummary(total == 0 ? DataStatus.NO_DATA : DataStatus.OK, total, cohorts,
                enrollmentCounts(enrollmentRepository.countAllActiveByStatus(),
                        enrollmentRepository.countAllWithdrawn()),
                professorRepository.countAllActiveProfessors(), Instant.now());
    }

    private void ensureCanRead(UUID courseCohortId) {
        if (membershipResolver.canReadAnyCohort()) {
            return;
        }
        CohortMembership membership = membershipResolver.getMembership(courseCohortId);
        if (!membership.isCanWrite()) {
            throw forbidden();
        }
    }

    private AttendanceTotals attendance(CourseCohort cohort, LocalDate from, LocalDate to) {
        UUID courseCohortId = cohort.getId();
        AttendanceHistoryService.Totals totals = from == null && to == null
                ? attendanceHistoryService.loadTotals(courseCohortId)
                : attendanceHistoryService.loadTotalsInRange(courseCohortId, from, to);
        Boolean takenToday = attendanceToday.takenToday(courseCohortId,
                cohort.getSettings() == null ? null : cohort.getSettings().get(CohortSettingsValidator.CLASS_DAYS_KEY));
        return attendanceTotals(totals, cohort.getOrganizationId(), takenToday);
    }

    private AttendanceTotals attendanceTotals(AttendanceHistoryService.Totals totals, UUID organizationId,
                                              Boolean takenToday) {
        DataStatus status;
        if (totals.classesGiven() == 0 || totals.averageAttendancePercent() == null) {
            status = DataStatus.NO_DATA;
        } else if (minimumSample.isReachedBy(organizationId, totals.measuredStudents())) {
            status = DataStatus.OK;
        } else {
            status = DataStatus.INSUFFICIENT_SAMPLE;
        }
        Threshold threshold = totals.threshold();
        boolean byPercent = threshold != null && threshold.type() == AbsenceThresholdType.PERCENT;
        boolean byCount = threshold != null && threshold.type() == AbsenceThresholdType.COUNT;
        return new AttendanceTotals(status, totals.classesGiven(),
                status == DataStatus.OK ? totals.averageAttendancePercent() : null, totals.flaggedCount(),
                byPercent ? FULL_PERCENT - threshold.percent() : null,
                byCount ? Integer.valueOf(threshold.count()) : null, takenToday);
    }

    private static EnrollmentCounts enrollmentCounts(List<Object[]> rows, long withdrawn) {
        Map<EnrollmentStatus, Long> byStatus = zeroed(EnrollmentStatus.class);
        for (Object[] row : rows) {
            byStatus.put((EnrollmentStatus) row[0], (Long) row[1]);
        }
        return new EnrollmentCounts(byStatus.values().stream().mapToLong(Long::longValue).sum(), byStatus, withdrawn);
    }

    private static <E extends Enum<E>> Map<E, Long> zeroed(Class<E> type) {
        Map<E, Long> counts = new EnumMap<>(type);
        for (E value : type.getEnumConstants()) {
            counts.put(value, 0L);
        }
        return counts;
    }

    private static ResponseStatusException forbidden() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, CohortMembershipResolver.FORBIDDEN_MESSAGE);
    }
}

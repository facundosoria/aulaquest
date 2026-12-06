package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceStudentSummaryDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSummaryService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceAccessService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceSummaryService.StudentSummary;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import java.time.LocalDate;
import java.util.UUID;

/** Attendance reads for other services and the cohort staff; the cohort membership is enforced the same way as /attendance/history. */
@SuppressWarnings("PMD.CommentSize")
@Controller
public class AttendanceServiceApiController implements AttendanceServiceApi {

    /** Permission for reading attendance data, the same as /attendance/history. */
    private static final String ATTENDANCE_READ = "course.attendances.read";

    /** Scope a service principal needs to read the summary. */
    private static final String SERVICE_READ_SCOPE = "course.attendance.read";

    /** Attendance of a student in a date range. */
    private final AttendanceSummaryService summaryService;

    /** Authorization of the module, the same read rule as /attendance/history. */
    private final AttendanceAccessService accessService;

    /** Authenticated user supplier, to tell a person from a service token. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * Creates the controller.
     *
     * @param summaries attendance of a student in a date range
     * @param access authorization of the attendance module
     * @param userProvider authenticated user supplier
     */
    public AttendanceServiceApiController(AttendanceSummaryService summaries,
                                          AttendanceAccessService access,
                                          CurrentUserProvider userProvider) {
        this.summaryService = summaries;
        this.accessService = access;
        this.currentUserProvider = userProvider;
    }

    /** {@inheritDoc} Present, total and percentage of the range. */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('" + SERVICE_READ_SCOPE + "'))")
    @RequirePermission(value = ATTENDANCE_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"},
            serviceScopes = SERVICE_READ_SCOPE)
    public ResponseEntity<AttendanceStudentSummaryDto> getStudentAttendanceSummary(
            UUID courseCohortId, UUID studentId, LocalDate from, LocalDate to) {
        if (!currentUserProvider.hasRole("MS")) {
            accessService.requireRead(courseCohortId);
        }
        StudentSummary summary = summaryService.summarize(courseCohortId, studentId, from, to);
        return ResponseEntity.ok(new AttendanceStudentSummaryDto()
                .courseCohortId(summary.courseCohortId())
                .studentId(summary.studentId())
                .from(summary.from())
                .to(summary.to())
                .present(summary.present())
                .total(summary.total())
                .attendancePercent(summary.attendancePercent()));
    }
}

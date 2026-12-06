package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceClaimDto;
import ar.edu.utn.frc.tup.p4.dtos.AttendanceMyHistoryDto;
import ar.edu.utn.frc.tup.p4.mappers.AttendanceMapper;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceHistoryService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentService;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentService.Claim;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceStudentService.Device;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceTicketService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.util.WebUtils;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Endpoints of the QR flow that need a student session and the ticket cookie. */
@SuppressWarnings("PMD.CommentSize")
@Controller
public class AttendanceStudentApiController implements AttendanceStudentApi {

    /** Permission for a student to access their own attendance. */
    private static final String ATTENDANCE_SELF = "course.attendance.self";

    /** Cookie users-service gives each browser at login; it is never returned or logged. */
    private static final String DEVICE_COOKIE = "fu_did";

    /** Shape of a device id: users-service only accepts a UUID. */
    private static final Pattern DEVICE_ID = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    /** Student side of the QR flow. */
    private final AttendanceStudentService studentService;

    /** Authenticated user supplier. */
    private final CurrentUserProvider currentUserProvider;

    /** Current request, to read the ticket cookie. */
    private final HttpServletRequest request;

    /** Attendance history of the student. */
    private final AttendanceHistoryService historyService;

    /** Converts results into DTOs. */
    private final AttendanceMapper mapper;

    /**
     * Creates the controller.
     *
     * @param students student side of the QR flow
     * @param userProvider authenticated user supplier
     * @param servletRequest current request
     * @param history attendance history service
     * @param attendanceMapper converts results into DTOs
     */
    public AttendanceStudentApiController(AttendanceStudentService students, CurrentUserProvider userProvider,
                                          HttpServletRequest servletRequest,
                                          AttendanceHistoryService history, AttendanceMapper attendanceMapper) {
        this.studentService = students;
        this.currentUserProvider = userProvider;
        this.request = servletRequest;
        this.historyService = history;
        this.mapper = attendanceMapper;
    }

    /** {@inheritDoc} Which class the student is about to confirm. */
    @Override
    @RequirePermission(value = ATTENDANCE_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<AttendanceClaimDto> getAttendanceClaim() {
        return ResponseEntity.ok(toDto(studentService.status(currentUserProvider.getUserId(), ticket())));
    }

    /** {@inheritDoc} Registers the attendance of the student. */
    @Override
    @RequirePermission(value = ATTENDANCE_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<AttendanceClaimDto> confirmAttendance() {
        return ResponseEntity.ok(toDto(studentService.confirm(currentUserProvider.getUserId(), ticket(), device())));
    }

    /** {@inheritDoc} Only the marks of the authenticated student. */
    @Override
    @RequirePermission(value = ATTENDANCE_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<AttendanceMyHistoryDto> getMyAttendanceHistory(UUID courseCohortId) {
        return ResponseEntity.ok(mapper.toDto(historyService.getMyHistory(courseCohortId)));
    }

    private Device device() {
        Cookie cookie = WebUtils.getCookie(request, DEVICE_COOKIE);
        // Anything that is not a UUID is no device; users-service stores the id in lower case.
        String deviceId = cookie != null && DEVICE_ID.matcher(cookie.getValue()).matches()
                ? cookie.getValue().toLowerCase(Locale.ROOT) : null;
        return new Device(deviceId,
                request.getHeader(IdentityHeaders.SESSION_ID));
    }

    private String ticket() {
        Cookie cookie = WebUtils.getCookie(request, AttendanceTicketService.COOKIE_NAME);
        return cookie == null ? null : cookie.getValue();
    }

    private AttendanceClaimDto toDto(Claim claim) {
        return new AttendanceClaimDto()
                .classId(claim.session().getId())
                .classDate(claim.session().getClassDate())
                .label(claim.session().getLabel())
                .registered(claim.registered());
    }
}

package com.utn.socialnotifications.bienestar.api;

import com.utn.socialnotifications.bienestar.service.WellbeingAttendanceService;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read API of the wellbeing score.
 *
 * <p>Only the authenticated student can read their own state: the identifier comes from the gateway
 * principal, never from the request.</p>
 */
@RestController
@RequestMapping("/api/notifications/cursos")
@SuppressWarnings("PMD.CommentSize")
public class WellbeingController {

    /** Read service. */
    private final WellbeingReadService readService;

    /** Weekly attendance source. */
    private final WellbeingAttendanceService attendanceService;

    /** Organization of the caller, validated by the gateway. */
    private final OrganizationContext organizationContext;

    /** Guards the course before exposing its student wellbeing view. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the controller.
     *
     * @param service read service.
     * @param attendance weekly attendance source.
     */
    public WellbeingController(final WellbeingReadService service,
                               final WellbeingAttendanceService attendance) {
        this(service, attendance, new OrganizationResourceGuard(), new OrganizationContext());
    }

    /**
     * Creates the controller with organization-aware course checks.
     *
     * @param service read service.
     * @param attendance weekly attendance source.
     * @param resourceGuard organization resource guard.
     * @param context organization of the caller.
     */
    @Autowired
    public WellbeingController(final WellbeingReadService service,
                               final WellbeingAttendanceService attendance,
                               final OrganizationResourceGuard resourceGuard,
                               final OrganizationContext context) {
        this.readService = service;
        this.attendanceService = attendance;
        this.organizationGuard = resourceGuard;
        this.organizationContext = context;
    }

    /**
     * Returns the wellbeing of the caller in one course.
     *
     * @param courseId course identifier.
     * @param principal authenticated caller.
     * @return stored state, or a 200 without data when nothing was calculated yet.
     */
    @GetMapping("/{courseId}/bienestar/me")
    @PreAuthorize("isAuthenticated() and principal.isUser()")
    public WellbeingMeResponse me(@PathVariable final UUID courseId,
                                  @AuthenticationPrincipal final GatewayPrincipal principal) {
        organizationGuard.requireCourse(courseId);
        final UUID studentId = studentId(principal);
        readService.requireMembership(studentId, courseId);
        final WellbeingAttendanceView attendance = attendanceService.weeklyAttendance(courseId,
                organizationContext.currentOrganizationId(), studentId);
        return readService.readForStudent(studentId, courseId, attendance);
    }

    private static UUID studentId(final GatewayPrincipal principal) {
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException notAUuid) {
            throw new AccessDeniedException("the caller identifier is not a valid user id", notAUuid);
        }
    }
}

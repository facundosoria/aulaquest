package com.utn.socialnotifications.notifications.iagovernance.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.dto.CourseCalibrationResponse;
import com.utn.socialnotifications.notifications.iagovernance.GovernanceRoles;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read of the projected calibration state of a course (G02 HU2/6).
 *
 * <p>Serves the {@code GET /api/notifications/admin/courses/{courseId}/calibration-status} contract
 * declared by the story, so the governance console can show why a course was alerted.
 *
 * <p>Both recipients of a governance alert reach it. Every alert carries a deep link to this
 * course's calibration state, and the docente titular is the alert's primary recipient: leaving the
 * endpoint for admins only made the link answer 403 to exactly the person the story is about, which
 * is what CA3 forbids. A docente is restricted to the courses where the projection records them as
 * titular, so the deep link of their own alert works and somebody else's course does not.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/admin/courses")
@Tag(name = "AI governance", description = "Governance and calibration alerts for docentes and admins")
public class CourseCalibrationAdminController {

    /** Authority granted to platform administrators. */
    private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

    /** Projection reads. */
    private final CourseCalibrationProjectionService projectionService;

    /**
     * Creates the controller.
     *
     * @param projections projection reads.
     */
    public CourseCalibrationAdminController(final CourseCalibrationProjectionService projections) {
        this.projectionService = projections;
    }

    /**
     * Reads the projected calibration state of a course.
     *
     * @param principal authenticated caller.
     * @param authentication granted authorities of the caller.
     * @param courseId affected course.
     * @param organizationId organization context injected by the gateway; absent answers 404.
     * @return the projected calibration state.
     */
    @GetMapping("/{courseId}/calibration-status")
    @RequirePermission(value = "notifications.ia-governance.read",
            legacyRoles = {"ADMIN", GovernanceRoles.DOCENTE_PERMISSION_ROLE})
    @Operation(summary = "Read the projected AI calibration state of a course")
    @ApiResponse(responseCode = "200", description = "Projected calibration state")
    @ApiResponse(responseCode = "403", description = "Caller is a docente of another course")
    @ApiResponse(responseCode = "404", description = "No calibration state is projected for the course")
    public CourseCalibrationResponse calibrationStatus(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                       final Authentication authentication,
                                                       @PathVariable final UUID courseId,
                                                       @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID,
                                                               required = false) final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        CourseIaCalibration calibration = projectionService.findByCourseId(organizationId, courseId);
        if (!isAdmin(authentication) && !callerId(principal).equals(calibration.getTitularDocenteId())) {
            throw ApiException.notTheCourseTitular();
        }
        return CourseCalibrationResponse.from(calibration);
    }

    /**
     * Extracts the caller identifier from the gateway principal.
     *
     * @param principal authenticated caller.
     * @return the caller identifier.
     */
    private static UUID callerId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null) {
            throw ApiException.notAuthenticated();
        }
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException exception) {
            throw ApiException.missingUserIdentity(exception);
        }
    }

    /**
     * Tells whether the caller holds the ADMIN role, which grants global visibility.
     *
     * @param authentication granted authorities of the caller.
     * @return true when the caller is an administrator.
     */
    private static boolean isAdmin(final Authentication authentication) {
        return authentication != null
                && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(ADMIN_AUTHORITY::equals);
    }
}

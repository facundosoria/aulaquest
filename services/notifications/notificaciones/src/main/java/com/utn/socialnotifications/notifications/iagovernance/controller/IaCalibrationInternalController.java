package com.utn.socialnotifications.notifications.iagovernance.controller;

import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.iagovernance.dto.CalibrationStatusRequest;
import com.utn.socialnotifications.notifications.iagovernance.dto.CourseCalibrationResponse;
import com.utn.socialnotifications.notifications.iagovernance.dto.CourseProjectionRequest;
import com.utn.socialnotifications.notifications.iagovernance.dto.RecalibrationResultRequest;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.notifications.iagovernance.service.DeviationAlertProcessor;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveCalibrationScanner;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service-to-service intake of AI calibration data (G02 HU2/6).
 *
 * <p>Implements the two contracts the story declares for the calibration engine, plus the calendar
 * intake the preventive scan depends on. Reporting calibration state only refreshes the local
 * projection; deciding whether a deviation crosses the tolerance of PAR-14 belongs to the deviation
 * processor of T02, and deciding whether a cohort is running out of time belongs to the scanner of
 * T03.
 *
 * <p>Access is restricted to internal service callers, the same rule the internal render endpoint
 * uses: no end user, not even an ADMIN, may write calibration state by hand.
 */
@SuppressWarnings("PMD.CommentSize")
@RestController
@RequestMapping("${app.api.private-path}/internal/ia")
@Tag(name = "Internal AI calibration", description = "Service-to-service intake of AI calibration state")
public class IaCalibrationInternalController {

    /** Only internal services may report calibration state. */
    private static final String SERVICE_ONLY = "authentication.principal.isService()"
            + " and hasAuthority('notifications.ia-calibration.write')";

    /** Projection updates. */
    private final CourseCalibrationProjectionService projectionService;

    /** Threshold evaluation and alerting for reported deviations. */
    private final DeviationAlertProcessor deviationProcessor;

    /** Preventive evaluation of a cohort whose calendar data just arrived. */
    private final PreventiveCalibrationScanner preventiveScanner;

    /**
     * Creates the controller.
     *
     * @param projections projection updates.
     * @param deviations threshold evaluation for reported deviations.
     * @param scanner preventive evaluation of a refreshed cohort.
     */
    public IaCalibrationInternalController(final CourseCalibrationProjectionService projections,
                                           final DeviationAlertProcessor deviations,
                                           final PreventiveCalibrationScanner scanner) {
        this.projectionService = projections;
        this.deviationProcessor = deviations;
        this.preventiveScanner = scanner;
    }

    /**
     * Resolves the organization of a service call: the {@code X-Organization-Id} the caller forwards.
     * A call without organization is answered 404.
     *
     * @param organizationId header forwarded by the caller, possibly null.
     * @return the organization the call acts on.
     */
    private UUID organizationOf(final UUID organizationId) {
        if (organizationId == null) {
            throw ApiException.organizationContextRequired();
        }
        return organizationId;
    }

    /**
     * Records the calendar data of a course or cohort and checks it against the preventive rule
     * right away (RF-IA-36b).
     *
     * <p>The check runs on arrival and not only on the next daily sweep, because a cohort may be
     * created with less time left than the window itself: waiting for the morning job would spend
     * a good part of the remaining margin in silence.
     *
     * @param request reported calendar data.
     * @param organizationId organization the service call acts on; required.
     * @return the refreshed projection.
     */
    @PostMapping("/course-projection")
    @PreAuthorize(SERVICE_ONLY)
    @Operation(summary = "Record the calendar data of a course or cohort")
    @ApiResponse(responseCode = "200", description = "Projection refreshed and evaluated")
    @ApiResponse(responseCode = "400", description = "Malformed request")
    @ApiResponse(responseCode = "403", description = "Access denied: caller is not an internal service")
    public CourseCalibrationResponse recordCourseProjection(
            @Valid @RequestBody final CourseProjectionRequest request,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId) {
        Instant reportedAt = Instant.now();
        CourseIaCalibration refreshed = projectionService.projectCourse(organizationOf(organizationId),
                request.courseId(), request.toProjection(), reportedAt);
        preventiveScanner.evaluate(refreshed, reportedAt);
        return CourseCalibrationResponse.from(refreshed);
    }

    /**
     * Records the deviation measured by the periodic re-calibration (RF-IA-32).
     *
     * @param request measured deviation.
     * @param organizationId organization the service call acts on; required.
     * @return the refreshed projection.
     */
    @PostMapping("/recalibration-result")
    @PreAuthorize(SERVICE_ONLY)
    @Operation(summary = "Record the deviation measured by the periodic re-calibration")
    @ApiResponse(responseCode = "200", description = "Projection refreshed")
    @ApiResponse(responseCode = "400", description = "Malformed request or negative deviation")
    @ApiResponse(responseCode = "403", description = "Access denied: caller is not an internal service")
    public CourseCalibrationResponse recordRecalibrationResult(
            @Valid @RequestBody final RecalibrationResultRequest request,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId) {
        Instant reportedAt = Instant.now();
        CourseIaCalibration refreshed = projectionService.recordRecalibrationResult(organizationOf(organizationId),
                request.courseId(), request.deviationMetric(), reportedAt);
        deviationProcessor.process(refreshed, request.toMeasurement(), reportedAt, null);
        return CourseCalibrationResponse.from(refreshed);
    }

    /**
     * Records the calibration status of a course, including the docente's approval (RF-IA-36b).
     *
     * @param request reported calibration status.
     * @param organizationId organization the service call acts on; required.
     * @return the refreshed projection.
     */
    @PostMapping("/calibration-status")
    @PreAuthorize(SERVICE_ONLY)
    @Operation(summary = "Record the calibration status reported by the engine")
    @ApiResponse(responseCode = "200", description = "Projection refreshed")
    @ApiResponse(responseCode = "400", description = "Malformed request or approval without docente")
    @ApiResponse(responseCode = "403", description = "Access denied: caller is not an internal service")
    public CourseCalibrationResponse recordCalibrationStatus(
            @Valid @RequestBody final CalibrationStatusRequest request,
            @RequestHeader(value = IdentityHeaders.ORGANIZATION_ID, required = false) final UUID organizationId) {
        return CourseCalibrationResponse.from(projectionService.recordCalibrationStatus(
                organizationOf(organizationId), request.courseId(), request.status(), request.docenteId(),
                Instant.now()));
    }
}

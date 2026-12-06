package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterConfigurationResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterEffectiveValueDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseParameterValueDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseParameter.CourseCohortParameterConfigurationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * REST controller implementing the generated Course Cohort Parameters
 * API contract.
 */
@Controller
@SuppressWarnings({"PMD.CommentRequired", "PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CourseCohortParameterConfigurationController implements CourseCohortParametersApi {

    /**
     * Its legacyRoles keep STUDENT for student TAs; the per-cohort write
     * check in the service is what stops every other student.
     */
    private static final String COHORT_CONFIGURE = "course.cohort.configure";
    /** Catalogue permission course.cohort-parameters.read. */
    private static final String COHORT_PARAMETERS_READ = "course.cohort-parameters.read";

    /** Service for cohort parameter configuration business logic. */
    private final CourseCohortParameterConfigurationService service;

    /** Current authenticated user/service provider. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * Constructs the controller.
     *
     * @param service parameter service
     * @param currentUserProvider current user provider
     */
    public CourseCohortParameterConfigurationController(
            CourseCohortParameterConfigurationService service,
            CurrentUserProvider currentUserProvider) {
        this.service = service;
        this.currentUserProvider = currentUserProvider;
    }

    /**
     * Gets effective COURSE parameters of a cohort.
     *
     * @param id cohort identifier
     * @return effective parameter configuration
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('course.parameters.read'))")
    @RequirePermission(value = COHORT_PARAMETERS_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"},
            serviceScopes = "course.parameters.read")
    public ResponseEntity<CourseParameterConfigurationResponseDto> getCourseCohortParameterConfiguration(
            UUID id) {
        return response(currentUserProvider.hasRole("MS")
                ? serviceForService(id)
                : service.get(id));
    }

    /**
     * Gets one effective COURSE parameter of a cohort.
     *
     * @param id cohort identifier
     * @param key parameter key
     * @return effective parameter value
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('course.parameters.read'))")
    @RequirePermission(value = COHORT_PARAMETERS_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"},
            serviceScopes = "course.parameters.read")
    public ResponseEntity<CourseParameterEffectiveValueDto> getCourseCohortParameter(
            UUID id, String key) {
        if (currentUserProvider.hasRole("MS")) {
            return ResponseEntity.ok(service.getForService(id, key));
        }
        CourseParameterConfigurationResponseDto all = service.get(id);
        CourseParameterValueDto value = all.getParameters().get(key);
        if (value == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Parameter is not enabled for cohort overrides: " + key);
        }
        CourseParameterEffectiveValueDto dto = new CourseParameterEffectiveValueDto()
                .courseCohortId(id)
                .key(key)
                .configurationRevision(all.getRevision())
                .value(value.getValue() != null && value.getValue().isPresent() ? value.getValue().get() : null)
                .globalVersion(value.getGlobalVersion())
                .mode(value.getMode() != null ? CourseParameterEffectiveValueDto.ModeEnum.fromValue(value.getMode().getValue()) : null)
                .overridden(value.getOverridden())
                .basedOnGlobalVersion(value.getBasedOnGlobalVersion() != null && value.getBasedOnGlobalVersion().isPresent()
                        ? value.getBasedOnGlobalVersion().get() : null)
                .updatedBy(value.getUpdatedBy() != null && value.getUpdatedBy().isPresent()
                        ? value.getUpdatedBy().get() : null)
                .updatedAt(value.getUpdatedAt() != null && value.getUpdatedAt().isPresent()
                        ? value.getUpdatedAt().get() : null)
                .name(value.getName() != null && value.getName().isPresent() ? value.getName().get() : null)
                .description(value.getDescription() != null && value.getDescription().isPresent()
                        ? value.getDescription().get() : null)
                .valueType(value.getValueType() != null && value.getValueType().isPresent()
                        ? value.getValueType().get() : null)
                .constraints(value.getConstraints() != null && value.getConstraints().isPresent()
                        ? value.getConstraints().get() : null);
        return ResponseEntity.ok(dto);
    }

    /** Returns the effective value through the service-oriented parameters route. */
    @Override
    @PreAuthorize("hasRole('MS') and hasAuthority('course.parameters.read')")
    @RequirePermission(value = COHORT_PARAMETERS_READ, serviceScopes = "course.parameters.read")
    public ResponseEntity<CourseParameterEffectiveValueDto> getCurrentCourseCohortParameter(
            UUID id, String key, UUID organizationId) {
        return ResponseEntity.ok(service.getForService(id, key));
    }

    /**
     * Replaces supplied cohort parameter overrides.
     *
     * @param id cohort identifier
     * @param ifMatch strong quoted configuration revision
     * @param courseParameterConfigurationRequestDto overrides payload
     * @return updated parameter configuration
     */
    @Override
    @RequirePermission(value = COHORT_CONFIGURE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseParameterConfigurationResponseDto> putCourseCohortParameterConfiguration(
            UUID id, String ifMatch,
            CourseParameterConfigurationRequestDto courseParameterConfigurationRequestDto) {
        return response(service.update(id, courseParameterConfigurationRequestDto, ifMatch));
    }

    /**
     * Patches cohort parameter overrides.
     *
     * @param id cohort identifier
     * @param ifMatch strong quoted configuration revision
     * @param courseParameterConfigurationRequestDto overrides payload
     * @return updated parameter configuration
     */
    @Override
    @RequirePermission(value = COHORT_CONFIGURE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseParameterConfigurationResponseDto> patchCourseCohortParameterConfiguration(
            UUID id, String ifMatch,
            CourseParameterConfigurationRequestDto courseParameterConfigurationRequestDto) {
        return response(service.update(id, courseParameterConfigurationRequestDto, ifMatch));
    }

    /**
     * Restores a cohort parameter default.
     *
     * @param id cohort identifier
     * @param key parameter key
     * @param ifMatch strong quoted configuration revision
     * @return updated parameter configuration
     */
    @Override
    @RequirePermission(value = COHORT_CONFIGURE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<CourseParameterConfigurationResponseDto> restoreCourseCohortParameterDefault(
            UUID id, String key, String ifMatch) {
        return response(service.restore(id, key, ifMatch));
    }

    private ResponseEntity<CourseParameterConfigurationResponseDto> response(
            CourseParameterConfigurationResponseDto body) {
        return ResponseEntity.ok()
                .eTag("\"" + body.getRevision() + "\"")
                .body(body);
    }

    private CourseParameterConfigurationResponseDto serviceForService(UUID cohortId) {
        // Service callers commonly need the complete effective snapshot in one request.
        return service.getForService(cohortId);
    }
}

package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortStreakSettingsDto;
import ar.edu.utn.frc.tup.p4.mappers.StreakSettingsMapper;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortStreakSettingsService;
import ar.edu.utn.frc.tup.p4.services.courseCohort.StreakSettings;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import java.util.UUID;

/**
 * Streak settings of a cohort (issue #244). The challenge engine reads them
 * with a service token and organization_id; whoever belongs to the cohort and
 * the platform ADMIN read them, and who can change it replaces them.
 */
@Controller
public class CourseCohortStreakSettingsController implements CourseCohortStreakSettingsApi {

    /** Catalogue permission to change a cohort, its configuration included. */
    private static final String COHORT_WRITE = "course.cohort.write";
    /** Catalogue permission to read a cohort, its configuration included. */
    private static final String COHORT_READ = "course.cohort.read";

    /** Keeps and hands over the settings. */
    private final CohortStreakSettingsService service;
    /** Tells a service token from a person. */
    private final CurrentUserProvider caller;

    /**
     * @param streakSettingsService streak settings service
     * @param currentUserProvider caller of the request
     */
    public CourseCohortStreakSettingsController(CohortStreakSettingsService streakSettingsService,
                                                CurrentUserProvider currentUserProvider) {
        this.service = streakSettingsService;
        this.caller = currentUserProvider;
    }

    /**
     * The engine reads with its scope and organization_id; a person must
     * belong to the cohort, which the service checks.
     * @param id cohort identifier
     * @param organizationId organization a service asserts
     * @return the saved settings or the defaults
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and "
            + "(hasAuthority('course.cohorts.read') or hasAuthority('course.enrollment.read')))")
    @RequirePermission(value = COHORT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"},
            serviceScopes = {"course.cohorts.read", "course.enrollment.read"})
    public ResponseEntity<CourseCohortStreakSettingsDto> getCourseCohortStreakSettings(
            UUID id, UUID organizationId) {
        StreakSettings settings = caller.hasRole("MS") ? service.getForService(id) : service.get(id);
        return ResponseEntity.ok(StreakSettingsMapper.toDto(settings));
    }

    /**
     * @param id cohort identifier
     * @param courseCohortStreakSettingsDto the whole settings
     * @return what was saved
     */
    @Override
    @RequirePermission(value = COHORT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<CourseCohortStreakSettingsDto> putCourseCohortStreakSettings(
            UUID id, CourseCohortStreakSettingsDto courseCohortStreakSettingsDto) {
        StreakSettings saved = service.update(id, StreakSettingsMapper.toSettings(courseCohortStreakSettingsDto));
        return ResponseEntity.ok(StreakSettingsMapper.toDto(saved));
    }
}

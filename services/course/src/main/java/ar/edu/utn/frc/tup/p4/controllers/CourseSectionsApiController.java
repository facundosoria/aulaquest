package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.CohortRestrictionsDto;
import ar.edu.utn.frc.tup.p4.dtos.EffectiveSectionRestrictionsDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.ReorderSectionsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsResponseDto;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.CourseSectionResponseService;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionResponseService;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

/**
 * REST controller implementing the generated Course Section API contract.
 */
@Controller
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class CourseSectionsApiController implements CourseSectionsApi {

    /** Catalogue permission course.content.read. */
    private static final String CONTENT_READ = "course.content.read";
    /** Catalogue permission course.content-audit.read. */
    private static final String CONTENT_AUDIT_READ = "course.content-audit.read";
    /** Catalogue permission course.effective-restrictions.read. */
    private static final String EFFECTIVE_RESTRICTIONS_READ = "course.effective-restrictions.read";
    /**
     * Catalogue permission course.section-settings.write.
     * Its legacyRoles keep STUDENT for student TAs; the per-cohort write
     * check in the service is what stops every other student.
     */
    private static final String SECTION_SETTINGS_WRITE = "course.section-settings.write";
    /** Catalogue permission course.content.write. */
    private static final String CONTENT_WRITE = "course.content.write";
    /** Catalogue permission course.progress.self. */
    private static final String PROGRESS_SELF = "course.progress.self";

    /** Default page size when the pagination size parameter is not specified. */
    private static final int DEFAULT_PAGE_SIZE = 10;

    /** Service scope that authorizes the micro-to-micro section listing. */
    private static final String SERVICE_READ_SCOPE = "course.sections.read";

    /** Service scope that authorizes the micro-to-micro restriction reads. */
    private static final String SERVICE_RESTRICTIONS_SCOPE = "course.restrictions.read";

    /** Course Section operations answered as response DTOs. */
    private final CourseSectionResponseService sectionService;

    /** Restriction operations answered as response DTOs. */
    private final SectionRestrictionResponseService restrictionService;

    /** Tells which authority the authenticated principal holds. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * Creates the controller.
     * @param sections Course Section operations answered as response DTOs
     * @param restrictions restriction operations answered as response DTOs
     * @param userProvider authenticated principal lookup
     */
    public CourseSectionsApiController(CourseSectionResponseService sections,
                                       SectionRestrictionResponseService restrictions,
                                       CurrentUserProvider userProvider) {
        this.sectionService = sections;
        this.restrictionService = restrictions;
        this.currentUserProvider = userProvider;
    }

    /**
     * Creates a new section in a cohort.
     *
     * @param courseCohortId cohort identifier
     * @param request creation request body
     * @return 201 CREATED with the mapped response DTO
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<SectionResponseDto> createSection(
            UUID courseCohortId, CreateSectionRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(sectionService.create(courseCohortId, request));
    }

    /**
     * Retrieves a single section by identifier.
     *
     * @param courseSectionId section identifier
     * @return 200 OK with the mapped response DTO
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<SectionResponseDto> getSectionById(UUID courseSectionId) {
        return ResponseEntity.ok(sectionService.getById(courseSectionId));
    }

    /**
     * Reads effective settings with the section's visibility and cohort policy.
     * @param courseSectionId section identifier
     * @return settings and an ETag for conditional editing
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<SectionSettingsResponseDto> getSectionSettings(UUID courseSectionId) {
        return settingsResponse(sectionService.getSettings(courseSectionId));
    }

    /**
     * Replaces all editorial settings, retaining independent section visibility.
     * @param courseSectionId section identifier
     * @param request replacement document
     * @param ifMatch expected section revision
     * @return effective persisted settings and new ETag
     */
    @Override
    @RequirePermission(value = SECTION_SETTINGS_WRITE, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<SectionSettingsResponseDto> replaceSectionSettings(
            UUID courseSectionId, SectionSettingsRequestDto request, String ifMatch) {
        return settingsResponse(sectionService.writeSettings(courseSectionId, request, ifMatch, false));
    }

    /**
     * Merges supplied fields within settings groups atomically.
     * @param courseSectionId section identifier
     * @param request fields to update
     * @param ifMatch expected section revision
     * @return effective persisted settings and new ETag
     */
    @Override
    @RequirePermission(value = SECTION_SETTINGS_WRITE, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<SectionSettingsResponseDto> patchSectionSettings(
            UUID courseSectionId, SectionSettingsRequestDto request, String ifMatch) {
        return settingsResponse(sectionService.writeSettings(courseSectionId, request, ifMatch, true));
    }

    private ResponseEntity<SectionSettingsResponseDto> settingsResponse(SectionSettingsResponseDto settings) {
        return ResponseEntity.ok().eTag("\"" + settings.getRevision() + "\"").body(settings);
    }

    /**
     * Retrieves the complete administrative restriction configuration.
     *
     * @param courseSectionId section identifier
     * @return 200 OK with the current or default configuration
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and (hasAuthority('" + SERVICE_READ_SCOPE + "') "
            + "or hasAuthority('" + SERVICE_RESTRICTIONS_SCOPE + "')))")
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = {SERVICE_READ_SCOPE, SERVICE_RESTRICTIONS_SCOPE})
    public ResponseEntity<SectionRestrictionConfigurationDto> getSectionRestrictions(
            UUID courseSectionId) {
        return ResponseEntity.ok(restrictionService.get(courseSectionId));
    }

    /**
     * Lists the sections of a cohort scoped by person role or service scope.
     *
     * @param courseCohortId cohort identifier
     * @param page zero-based page index
     * @param size page size
     * @return 200 OK with the paginated response DTO
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and hasAuthority('" + SERVICE_READ_SCOPE + "'))")
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = SERVICE_READ_SCOPE)
    public ResponseEntity<SectionPageResponseDto> listCohortSections(
            UUID courseCohortId, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);

        boolean serviceReader = currentUserProvider.hasRole("MS")
                && currentUserProvider.hasAuthority(SERVICE_READ_SCOPE);
        return ResponseEntity.ok(sectionService.list(courseCohortId, pageable, serviceReader));
    }

    /** Marks the authenticated student's accessible section as completed. */
    @Override
    @RequirePermission(value = PROGRESS_SELF, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<SectionResponseDto> completeMySection(UUID courseSectionId) {
        return ResponseEntity.ok(sectionService.completeForCurrentStudent(courseSectionId));
    }

    /** Clears the authenticated student's manual completion mark. */
    @Override
    @RequirePermission(value = PROGRESS_SELF, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<Void> clearMySectionCompletion(UUID courseSectionId) {
        sectionService.clearCompletionForCurrentStudent(courseSectionId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Edits the title, description and visibility of a section.
     *
     * @param courseSectionId section identifier
     * @param request update request body
     * @return 200 OK with the mapped response DTO
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<SectionResponseDto> updateSection(
            UUID courseSectionId, UpdateSectionRequestDto request) {
        return ResponseEntity.ok(sectionService.update(courseSectionId, request));
    }

    /**
     * Applies the logical delete (baja) of a section.
     *
     * @param courseSectionId section identifier
     * @return 204 NO CONTENT
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<Void> deleteSection(UUID courseSectionId) {
        sectionService.delete(courseSectionId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Reorders the complete set of active sections of a cohort.
     *
     * @param courseCohortId cohort identifier
     * @param request reorder request body carrying the full set of IDs
     * @return 200 OK with the reordered sections
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<SectionPageResponseDto> reorderSections(
            UUID courseCohortId, ReorderSectionsRequestDto request) {
        List<UUID> orderedIds = request != null ? request.getOrderedSectionIds() : null;
        return ResponseEntity.ok(sectionService.reorder(courseCohortId, orderedIds));
    }

    /**
     * Atomically replaces the section's own restriction configuration.
     *
     * @param courseSectionId section identifier
     * @param request complete replacement configuration
     * @return 200 OK with the persisted configuration
     */
    @Override
    @RequirePermission(value = SECTION_SETTINGS_WRITE, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<SectionRestrictionConfigurationDto> replaceSectionRestrictions(
            UUID courseSectionId, SectionRestrictionConfigurationDto request) {
        return ResponseEntity.ok(restrictionService.replace(courseSectionId, request));
    }

    /**
     * Atomically replaces an activity's own restriction configuration.
     * Writers of the activity's cohort may configure it; read-only professors
     * are rejected by the shared cohort write policy.
     *
     * @param courseActivityId activity identifier
     * @param request complete replacement configuration
     * @return 200 OK with the persisted configuration
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<SectionRestrictionConfigurationDto> replaceActivityRestrictions(
            UUID courseActivityId, SectionRestrictionConfigurationDto request) {
        return ResponseEntity.ok(restrictionService.replaceForActivity(courseActivityId, request));
    }

    /**
     * Resolves, in one call, the restriction configuration of a section and
     * every ancestor, so consumers AND the chain instead of walking the tree.
     *
     * @param courseSectionId section identifier
     * @return 200 OK with own configuration first, then each ancestor's
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and (hasAuthority('" + SERVICE_READ_SCOPE + "') "
            + "or hasAuthority('" + SERVICE_RESTRICTIONS_SCOPE + "')))")
    @RequirePermission(value = EFFECTIVE_RESTRICTIONS_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR"},
            serviceScopes = {SERVICE_READ_SCOPE, SERVICE_RESTRICTIONS_SCOPE})
    public ResponseEntity<EffectiveSectionRestrictionsDto> getEffectiveSectionRestrictions(
            UUID courseSectionId) {
        return ResponseEntity.ok(restrictionService.getEffective(courseSectionId));
    }

    /**
     * Exposes one activity's restriction configuration to the Roadmap service.
     * Evaluation stays in Roadmap; Courses only publishes the configuration.
     *
     * @param courseActivityId activity identifier
     * @return 200 OK with the current or unrestricted default configuration
     */
    @Override
    @PreAuthorize("hasRole('ADMIN') or (hasRole('MS') and hasAuthority('" + SERVICE_RESTRICTIONS_SCOPE + "'))")
    @RequirePermission(value = CONTENT_AUDIT_READ, legacyRoles = {"ADMIN"},
            serviceScopes = SERVICE_RESTRICTIONS_SCOPE)
    public ResponseEntity<SectionRestrictionConfigurationDto> getActivityRestrictions(
            UUID courseActivityId) {
        return ResponseEntity.ok(restrictionService.getForActivity(courseActivityId));
    }

    /**
     * Exposes, in one call, every section and activity restriction set of a
     * cohort so authorized teaching staff or the Roadmap service can inspect them.
     *
     * @param courseCohortId cohort identifier
     * @return 200 OK with the configured restriction sets grouped by target
     */
    @Override
    @PreAuthorize("!hasRole('MS') or (hasRole('MS') and (hasAuthority('" + SERVICE_READ_SCOPE + "') "
            + "or hasAuthority('" + SERVICE_RESTRICTIONS_SCOPE + "')))")
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"},
            serviceScopes = {SERVICE_READ_SCOPE, SERVICE_RESTRICTIONS_SCOPE})
    public ResponseEntity<CohortRestrictionsDto> getCohortRestrictions(
            UUID courseCohortId) {
        return ResponseEntity.ok(restrictionService.getAllForCohort(courseCohortId));
    }
}

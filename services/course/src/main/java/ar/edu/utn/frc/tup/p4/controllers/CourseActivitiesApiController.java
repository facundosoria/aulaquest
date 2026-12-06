package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.ActivityResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivitySummaryPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.MaterialBatchItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.mappers.CourseMaterialBatchMapper;
import ar.edu.utn.frc.tup.p4.services.activity.CourseActivityService;
import ar.edu.utn.frc.tup.p4.services.material.CourseMaterialBatchService;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

/**
 * REST controller implementing the Course Activity API contract,
 * plus the service-to-service batch read of the activities and materials
 * of a cohort.
 */
@Controller
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class CourseActivitiesApiController implements CourseActivitiesApi {

    /** Default page size when the size query parameter is not specified. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Catalogue permission course.content.read. */
    private static final String CONTENT_READ = "course.content.read";
    /** Catalogue permission course.content-audit.read. */
    private static final String CONTENT_AUDIT_READ = "course.content-audit.read";
    /** Catalogue permission course.content.write. */
    private static final String CONTENT_WRITE = "course.content.write";

    /** Teacher-side activity operations. */
    private final CourseActivityService courseActivityService;

    /** Service-to-service material catalog read by batch. */
    private final CourseMaterialBatchService materialBatchService;

    /** Maps catalog items into their response DTOs. */
    private final CourseMaterialBatchMapper materialBatchMapper;

    /**
     * @param activityService teacher-side activity operations
     * @param materialService service-to-service material catalog read
     * @param materialMapper catalog item mapper
     */
    public CourseActivitiesApiController(CourseActivityService activityService,
                                         CourseMaterialBatchService materialService,
                                         CourseMaterialBatchMapper materialMapper) {
        this.courseActivityService = activityService;
        this.materialBatchService = materialService;
        this.materialBatchMapper = materialMapper;
    }

    /**
     * Lists the activities of a section applying role-based scoping and pagination.
     *
     * @param courseSectionId section identifier
     * @param page zero-based page index
     * @param size number of items per page
     * @return 200 OK with the paginated items
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<ActivitySummaryPageResponseDto> listSectionActivities(
            UUID courseSectionId, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        return ResponseEntity.ok(courseActivityService.listForSection(courseSectionId, pageable));
    }

    /**
     * Creates a hidden QUIZ at the end of the section.
     *
     * @param courseSectionId section identifier
     * @param request creation request body
     * @return 201 CREATED with the staff response
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<ActivityResponseDto> createQuizActivity(
            UUID courseSectionId, CreateQuizActivityRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(courseActivityService.createQuiz(courseSectionId, request));
    }

    /**
     * Retrieves the full activity definition for teaching staff.
     *
     * @param courseActivityId activity identifier
     * @return 200 OK with the staff response
     */
    @Override
    @RequirePermission(value = CONTENT_READ, legacyRoles = {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<ActivityResponseDto> getActivityById(UUID courseActivityId) {
        return ResponseEntity.ok(courseActivityService.getForStaff(courseActivityId));
    }

    /**
     * Edits a QUIZ.
     *
     * @param courseActivityId activity identifier
     * @param request update request body
     * @return 200 OK with the staff response
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<ActivityResponseDto> updateQuizActivity(
            UUID courseActivityId, UpdateQuizActivityRequestDto request) {
        return ResponseEntity.ok(courseActivityService.updateQuiz(courseActivityId, request));
    }

    /**
     * Applies the logical delete of an activity.
     *
     * @param courseActivityId activity identifier
     * @return 204 NO CONTENT
     */
    @Override
    @RequirePermission(value = CONTENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<Void> deactivateActivity(UUID courseActivityId) {
        courseActivityService.delete(courseActivityId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Reads the activities and materials of a cohort by batch of sections.
     * Service-to-service only: the gateway injects a service principal and the
     * scope is checked before the batch is resolved.
     * @param courseCohortId cohort the sections belong to
     * @param sectionIds sections to read
     * @return 200 OK with the items
     */
    @Override
    @PreAuthorize("hasRole('ADMIN') or (hasRole('MS') and hasAuthority('course.activities.read'))")
    @RequirePermission(value = CONTENT_AUDIT_READ, legacyRoles = {"ADMIN"},
            serviceScopes = "course.activities.read")
    public ResponseEntity<List<MaterialBatchItemResponseDto>> listCohortMaterialBatch(
            UUID courseCohortId, List<UUID> sectionIds) {
        return ResponseEntity.ok(materialBatchMapper.mapToDtos(
                materialBatchService.listForCohort(courseCohortId, sectionIds)));
    }
}

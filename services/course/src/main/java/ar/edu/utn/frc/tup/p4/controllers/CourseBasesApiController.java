package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;

import ar.edu.utn.frc.tup.p4.dtos.CourseBasePageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseBaseResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseBaseRequestDto;
import ar.edu.utn.frc.tup.p4.services.courseBase.CourseBaseService;

/**
 * Implementation of the generated Course Base API contract.
 */
@Controller
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class CourseBasesApiController implements CourseBasesApi {

    /** Default page size when the size query parameter is not specified. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Catalogue permission course.course-base.read. */
    private static final String COURSE_BASE_READ = "course.course-base.read";
    /** Catalogue permission course.course-base.write. */
    private static final String COURSE_BASE_WRITE = "course.course-base.write";

    /** Course Base business operations. */
    private final CourseBaseService courseBaseService;

    /**
     * Creates the controller.
     * @param service Course Base business operations
     */
    public CourseBasesApiController(CourseBaseService service) {
        this.courseBaseService = service;
    }

    /** This implementation delegates creation to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_WRITE, legacyRoles = {"GESTOR", "ADMIN"})
    public ResponseEntity<CourseBaseResponseDto> createCourseBase(
            CreateCourseBaseRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(courseBaseService.create(request));
    }

    /** This implementation delegates institution queries to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "ADMIN"})
    public ResponseEntity<CourseBasePageResponseDto> getCourseBasesByInstitutionId(
            UUID institutionId, Boolean includeInactive, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        return ResponseEntity.ok(courseBaseService.findAllByInstitutionId(
                institutionId, Boolean.TRUE.equals(includeInactive), pageable));
    }

    /** This implementation delegates edition to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_WRITE, legacyRoles = {"GESTOR", "ADMIN"})
    public ResponseEntity<CourseBaseResponseDto> updateCourseBase(UUID courseBaseId,
            UpdateCourseBaseRequestDto request) {
        return ResponseEntity.ok(courseBaseService.update(courseBaseId, request));
    }

    /** This implementation delegates lookup to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_READ, legacyRoles = {"GESTOR", "PROFESSOR", "ADMIN"})
    public ResponseEntity<CourseBaseResponseDto> getCourseBaseById(UUID courseBaseId) {
        return ResponseEntity.ok(courseBaseService.getById(courseBaseId));
    }

    /** This implementation delegates the listing to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_WRITE, legacyRoles = {"GESTOR", "ADMIN"})
    public ResponseEntity<List<CourseCohortItemResponseDto>> getCourseBaseCohorts(UUID courseBaseId) {
        return ResponseEntity.ok(courseBaseService.findCohorts(courseBaseId));
    }

    /** This implementation delegates deactivation to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_WRITE, legacyRoles = {"GESTOR", "ADMIN"})
    public ResponseEntity<Void> deactivateCourseBase(UUID courseBaseId) {
        courseBaseService.delete(courseBaseId);
        return ResponseEntity.noContent().build();
    }

    /** This implementation delegates reactivation to the Course Base service. */
    @Override
    @RequirePermission(value = COURSE_BASE_WRITE, legacyRoles = {"GESTOR", "ADMIN"})
    public ResponseEntity<Void> activateCourseBase(UUID courseBaseId) {
        courseBaseService.activate(courseBaseId);
        return ResponseEntity.noContent().build();
    }
}

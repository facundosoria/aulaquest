package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;

import ar.edu.utn.frc.tup.p4.dtos.CreateEnrollmentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentDecisionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusBatchRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusBatchResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.services.enrollment.EnrollmentResponseService;

/**
 * REST controller implementing the generated Enrollment API contract.
 */
@Controller
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public class EnrollmentsApiController implements EnrollmentsApi {

    /** Default page size when the size query parameter is not specified. */
    private static final int DEFAULT_PAGE_SIZE = 20;

    /** Catalogue permission course.enrollments.read. */
    private static final String ENROLLMENT_READ = "course.enrollments.read";
    /**
     * Catalogue permission course.enrollment.write.
     * Its legacyRoles keep STUDENT for student TAs; the per-cohort write
     * check in the service is what stops every other student.
     */
    private static final String ENROLLMENT_WRITE = "course.enrollment.write";
    /** Catalogue permission course.enrollment.self. */
    private static final String ENROLLMENT_SELF = "course.enrollment.self";

    /** Enrollment operations answered as response DTOs. */
    private final EnrollmentResponseService enrollmentService;

    /**
     * Creates the controller.
     *
     * @param service Enrollment operations answered as response DTOs
     */
    public EnrollmentsApiController(EnrollmentResponseService service) {
        this.enrollmentService = service;
    }

    /**
     * Lists the enrollments of a Course Cohort, optionally filtered by status.
     * @param courseCohortId Course Cohort identifier
     * @param status optional enrollment status filter
     * @return 200 OK with the paginated enrollments
     */
    @Override
    @RequirePermission(value = ENROLLMENT_READ, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT", "ADMIN"})
    public ResponseEntity<EnrollmentPageResponseDto> listCohortEnrollments(
            UUID courseCohortId, EnrollmentStatusDto status, Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);

        return ResponseEntity.ok(enrollmentService.list(courseCohortId, status, pageable));
    }

    /**
     * Sets the final academic status of enrollments of a Course Cohort.
     * @param courseCohortId Course Cohort identifier
     * @param request enrollments and the status of each one
     * @return 200 OK with the updated enrollments
     */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR"})
    public ResponseEntity<FinalAcademicStatusBatchResponseDto> setFinalAcademicStatuses(
            UUID courseCohortId, FinalAcademicStatusBatchRequestDto request) {
        return ResponseEntity.ok(enrollmentService.recordFinalStatuses(courseCohortId, request));
    }

    /**
     * Enrolls a student using a Course Cohort invitation code.
     *
     * @param request enrollment creation request body
     * @return 201 CREATED with the mapped response DTO
     */
    @Override
    @RequirePermission(value = ENROLLMENT_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<EnrollmentResponseDto> createEnrollment(
            CreateEnrollmentRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(enrollmentService.create(request));
    }

    /**
     * Approves a pending Enrollment by professor exception.
     *
     * @param id Enrollment identifier
     * @param request decision request carrying the mandatory reason
     * @return 200 OK with the updated Enrollment
     */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<EnrollmentResponseDto> approveEnrollmentException(
            UUID id, EnrollmentDecisionRequestDto request) {
        return ResponseEntity.ok(enrollmentService.approveException(id, request));
    }

    /**
     * Rejects a pending Enrollment request.
     * @param id Enrollment identifier
     * @param request decision request carrying the mandatory reason
     * @return 200 OK with the updated Enrollment
     */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<EnrollmentResponseDto> rejectEnrollment(
            UUID id, EnrollmentDecisionRequestDto request) {
        return ResponseEntity.ok(enrollmentService.reject(id, request));
    }

    /**
     * Withdraws an active Enrollment, keeping the audit of who, when and why.
     * @param id Enrollment identifier
     * @param request request carrying the mandatory reason
     * @return 200 OK with the withdrawn Enrollment
     */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<EnrollmentResponseDto> withdrawEnrollment(
            UUID id, EnrollmentDecisionRequestDto request) {
        return ResponseEntity.ok(enrollmentService.withdraw(id, request));
    }

    /**
     * Reactivates a previously withdrawn Enrollment or roster entry.
     * @param id Enrollment identifier
     * @return 200 OK with the reactivated Enrollment
     */
    @Override
    @RequirePermission(value = ENROLLMENT_WRITE, legacyRoles = {"GESTOR", "PROFESSOR", "STUDENT"})
    public ResponseEntity<EnrollmentResponseDto> reactivateEnrollment(UUID id) {
        return ResponseEntity.ok(enrollmentService.reactivate(id));
    }

    /**
     * Retrieves active cohort enrollments for the authenticated student with pagination.
     *
     * @param page zero-based page index
     * @param size number of items per page
     * @return 200 OK with the paginated student cohort enrollments
     */
    @Override
    @RequirePermission(value = ENROLLMENT_SELF, legacyRoles = {"STUDENT"})
    public ResponseEntity<StudentCohortEnrollmentPageResponseDto> getMyEnrollments(
            Integer page, Integer size) {
        int pageNumber = page != null ? page : 0;
        int pageSize = size != null ? size : DEFAULT_PAGE_SIZE;
        Pageable pageable = PageRequest.of(pageNumber, pageSize);
        return ResponseEntity.ok(enrollmentService.getMyActiveEnrollments(pageable));
    }

    /**
     * Lists the active enrollments of a student for a service consumer, of any
     * status. Only a service token with the course.enrollment.read scope may call
     * it, since the student identity comes from the query parameter.
     *
     * @param studentId external student identifier
     * @return 200 OK with the student's active cohort enrollments
     */
    @Override
    @PreAuthorize("hasRole('MS') and hasAuthority('course.enrollment.read')")
    @RequirePermission(value = ENROLLMENT_READ, serviceScopes = "course.enrollment.read")
    public ResponseEntity<List<StudentCohortEnrollmentDto>> listStudentEnrollments(
            UUID studentId, UUID organizationId) {
        return ResponseEntity.ok(enrollmentService.getEnrollmentsForStudent(studentId));
    }
}

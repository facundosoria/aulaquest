package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.dtos.CreateEnrollmentRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentDecisionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusBatchRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusBatchResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.mappers.EnrollmentMapper;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Builds the responses of the Enrollment endpoints so the controller never
 * handles entities. Each call keeps the transaction of the service it
 * delegates to.
 */
@Service
public class EnrollmentResponseService {

    /** Enrollment business operations. */
    private final EnrollmentService enrollmentService;

    /** Audited withdrawal operations. */
    private final EnrollmentWithdrawalService withdrawalService;

    /** Final academic status operations. */
    private final FinalAcademicStatusService finalAcademicStatusService;

    /** Maps enrollments into their responses. */
    private final EnrollmentMapper enrollmentMapper;

    /**
     * @param service Enrollment business operations
     * @param withdrawals audited withdrawal operations
     * @param finalStatuses final academic status operations
     * @param mapper Enrollment response mapper
     */
    public EnrollmentResponseService(EnrollmentService service,
                                     EnrollmentWithdrawalService withdrawals,
                                     FinalAcademicStatusService finalStatuses,
                                     EnrollmentMapper mapper) {
        this.enrollmentService = service;
        this.withdrawalService = withdrawals;
        this.finalAcademicStatusService = finalStatuses;
        this.enrollmentMapper = mapper;
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param status status to keep, null for every status
     * @param pageable requested page
     * @return the page of enrollments
     */
    public EnrollmentPageResponseDto list(UUID courseCohortId, EnrollmentStatusDto status,
                                          Pageable pageable) {
        EnrollmentStatus filter = status != null ? EnrollmentStatus.valueOf(status.name()) : null;
        return enrollmentMapper.mapToPageResponse(enrollmentService.list(courseCohortId, filter, pageable));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param request final statuses to record
     * @return the updated enrollments
     */
    public FinalAcademicStatusBatchResponseDto recordFinalStatuses(UUID courseCohortId,
                                                                   FinalAcademicStatusBatchRequestDto request) {
        return new FinalAcademicStatusBatchResponseDto().items(
                finalAcademicStatusService.recordFinalStatuses(courseCohortId, request).stream()
                        .map(enrollmentMapper::mapToDto)
                        .toList());
    }

    /**
     * @param request enrollment request of the current student
     * @return the created enrollment
     */
    public EnrollmentResponseDto create(CreateEnrollmentRequestDto request) {
        return enrollmentMapper.mapToDto(enrollmentService.create(request));
    }

    /**
     * @param enrollmentId Enrollment identifier
     * @param request decision with its reason
     * @return the approved enrollment
     */
    public EnrollmentResponseDto approveException(UUID enrollmentId, EnrollmentDecisionRequestDto request) {
        return enrollmentMapper.mapToDto(enrollmentService.approveException(enrollmentId, request));
    }

    /**
     * @param enrollmentId Enrollment identifier
     * @param request decision with its reason
     * @return the rejected enrollment
     */
    public EnrollmentResponseDto reject(UUID enrollmentId, EnrollmentDecisionRequestDto request) {
        return enrollmentMapper.mapToDto(enrollmentService.reject(enrollmentId, request));
    }

    /**
     * @param enrollmentId Enrollment identifier
     * @param request withdrawal reason
     * @return the withdrawn enrollment
     */
    public EnrollmentResponseDto withdraw(UUID enrollmentId, EnrollmentDecisionRequestDto request) {
        return enrollmentMapper.mapToDto(withdrawalService.withdraw(enrollmentId, request));
    }

    /**
     * @param enrollmentId Enrollment identifier
     * @return the reactivated enrollment
     */
    public EnrollmentResponseDto reactivate(UUID enrollmentId) {
        return enrollmentMapper.mapToDto(withdrawalService.reactivate(enrollmentId));
    }

    /**
     * @param pageable requested page
     * @return the paginated active enrollments of the current student
     */
    public StudentCohortEnrollmentPageResponseDto getMyActiveEnrollments(Pageable pageable) {
        return enrollmentMapper.mapToStudentCohortPageResponse(enrollmentService.getMyActiveEnrollments(pageable));
    }

    /**
     * @param studentId student identifier
     * @return the enrollments of that student
     */
    public List<StudentCohortEnrollmentDto> getEnrollmentsForStudent(UUID studentId) {
        return enrollmentMapper.mapToStudentCohortDtoList(enrollmentService.getEnrollmentsForStudent(studentId));
    }
}

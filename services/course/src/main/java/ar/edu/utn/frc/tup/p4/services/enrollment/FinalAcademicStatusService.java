package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusBatchRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.FinalAcademicStatusItemDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.SystemParameter;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.exceptions.FieldValidationException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import ar.edu.utn.frc.tup.p4.repositories.SystemParameterRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CourseCohortService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Sets the final academic status of the students of a cohort before it is
 * archived (#239): the archive refuses a cohort while a validated enrollment
 * has none. The batch is atomic and partial: the enrollments not sent keep
 * their status, and any failed item leaves the whole batch unsaved.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class FinalAcademicStatusService {

    /** Name of the batch member in the per-field errors. */
    private static final String ITEMS_FIELD = "items";

    /** Persistence repository for Enrollment entities. */
    private final EnrollmentRepository enrollmentRepository;

    /** Persistence repository for Course Cohort entities. */
    private final CourseCohortRepository courseCohortRepository;

    /** Reads the allowed codes from system_parameter. */
    private final SystemParameterRepository systemParameterRepository;

    /** Resolves cohort membership and write access for the authenticated user. */
    private final CourseCohortService courseCohortService;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /**
     * @param enrollments persistence for Enrollments
     * @param cohorts persistence for Course Cohorts
     * @param parameters system_parameter catalog
     * @param cohortService resolves cohort membership and write access
     * @param userProvider authenticated user supplier
     */
    public FinalAcademicStatusService(EnrollmentRepository enrollments,
                                      CourseCohortRepository cohorts,
                                      SystemParameterRepository parameters,
                                      CourseCohortService cohortService,
                                      CurrentUserProvider userProvider) {
        this.enrollmentRepository = enrollments;
        this.courseCohortRepository = cohorts;
        this.systemParameterRepository = parameters;
        this.courseCohortService = cohortService;
        this.currentUserProvider = userProvider;
    }

    /**
     * Sets the final academic status of the given enrollments. Only a GESTOR
     * or a professor assigned with write permission can do it, and only while
     * the cohort is ACTIVE; the last value sent wins.
     *
     * @param cohortId Course Cohort identifier
     * @param request enrollments and the status of each one
     * @return the updated enrollments, in the order of the request
     */
    @Transactional
    public List<Enrollment> recordFinalStatuses(UUID cohortId, FinalAcademicStatusBatchRequestDto request) {
        // Mismo lock que el archivado: si los dos llegan juntos, uno espera al otro
        // y el archivado nunca ve un lote a medio guardar.
        CourseCohort cohort = courseCohortRepository.findByIdAndActiveTrueForUpdate(cohortId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Course Cohort not found"));

        CohortMembership membership = courseCohortService.getMembership(cohortId);
        if (!membership.isCanWrite()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, CourseCohortService.FORBIDDEN_MESSAGE);
        }
        if (cohort.getStatus() != CohortStatus.ACTIVE) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_COHORT_NOT_ACTIVE,
                    Map.of("status", cohort.getStatus().name()),
                    "Final academic statuses can only be set on an ACTIVE Course Cohort");
        }

        List<FinalAcademicStatusItemDto> items = validItems(request);
        Map<UUID, Enrollment> enrollments = enrollmentRepository
                .findAllById(items.stream().map(FinalAcademicStatusItemDto::getEnrollmentId).toList())
                .stream()
                .collect(Collectors.toMap(Enrollment::getId, Function.identity()));

        // Se revisa todo el lote antes de tocar una sola matricula: un item que
        // falla no deja cambios a medias ni siquiera en el contexto de persistencia.
        for (FinalAcademicStatusItemDto item : items) {
            assertFinalizable(enrollments.get(item.getEnrollmentId()), cohortId, item.getEnrollmentId());
        }
        UUID userId = currentUserProvider.getUserId();
        List<Enrollment> updated = new ArrayList<>(items.size());
        for (FinalAcademicStatusItemDto item : items) {
            Enrollment enrollment = enrollments.get(item.getEnrollmentId());
            enrollment.recordFinalAcademicStatus(item.getFinalAcademicStatus().trim(), userId);
            updated.add(enrollment);
        }
        return enrollmentRepository.saveAll(updated);
    }

    private List<FinalAcademicStatusItemDto> validItems(FinalAcademicStatusBatchRequestDto request) {
        List<FinalAcademicStatusItemDto> items = request == null ? null : request.getItems();
        if (items == null || items.isEmpty()) {
            throw new FieldValidationException(List.of(fieldError(ITEMS_FIELD,
                    FieldValidationErrorCodeDto.REQUIRED, Map.of(), "must contain at least one item")));
        }
        List<String> allowed = systemParameterRepository.findActiveCodes(SystemParameter.FINAL_ACADEMIC_STATUS);
        List<FieldValidationErrorDto> errors = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (int index = 0; index < items.size(); index++) {
            FinalAcademicStatusItemDto item = items.get(index);
            String prefix = ITEMS_FIELD + "[" + index + "].";
            checkEnrollmentId(item == null ? null : item.getEnrollmentId(), prefix, seen, errors);
            checkStatus(item == null ? null : item.getFinalAcademicStatus(), prefix, allowed, errors);
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        return items;
    }

    private static void checkEnrollmentId(UUID enrollmentId, String prefix, Set<UUID> seen,
                                          List<FieldValidationErrorDto> errors) {
        if (enrollmentId == null) {
            errors.add(fieldError(prefix + "enrollment_id", FieldValidationErrorCodeDto.REQUIRED,
                    Map.of(), "must not be null"));
        } else if (!seen.add(enrollmentId)) {
            errors.add(fieldError(prefix + "enrollment_id", FieldValidationErrorCodeDto.DUPLICATE,
                    Map.of("enrollmentId", enrollmentId), "is repeated in the batch"));
        }
    }

    private static void checkStatus(String status, String prefix, List<String> allowed,
                                    List<FieldValidationErrorDto> errors) {
        if (!StringUtils.hasText(status)) {
            errors.add(fieldError(prefix + "final_academic_status", FieldValidationErrorCodeDto.REQUIRED,
                    Map.of(), "must not be blank"));
        } else if (!allowed.contains(status.trim())) {
            errors.add(fieldError(prefix + "final_academic_status", FieldValidationErrorCodeDto.INVALID_VALUE,
                    Map.of("allowed", allowed), "must be one of " + allowed));
        }
    }

    private static void assertFinalizable(Enrollment enrollment, UUID cohortId, UUID enrollmentId) {
        boolean finalizable = enrollment != null
                && enrollment.isActive()
                && enrollment.getStatus() == EnrollmentStatus.VALIDATED
                && cohortId.equals(enrollment.getCourseCohort().getId());
        if (!finalizable) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_ENROLLMENT_NOT_FINALIZABLE,
                    Map.of("enrollmentId", enrollmentId),
                    "Enrollment " + enrollmentId + " is not an active VALIDATED enrollment of this Course Cohort");
        }
    }

    private static FieldValidationErrorDto fieldError(String field, FieldValidationErrorCodeDto code,
                                                      Map<String, Object> params, String message) {
        return new FieldValidationErrorDto().field(field).code(code).params(params).message(message);
    }
}

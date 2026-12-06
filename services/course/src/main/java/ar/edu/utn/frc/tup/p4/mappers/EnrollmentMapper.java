package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentActivityCompletionRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mapper component to convert {@link Enrollment} entities into response DTOs.
 */
@Component
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class EnrollmentMapper {

    /** Logger instance for mapper operations. */
    private static final Logger LOGGER = LoggerFactory.getLogger(EnrollmentMapper.class);

    /** Factor to convert fractional progress to a percentage integer. */
    private static final int PERCENTAGE_FACTOR = 100;

    /** External client to fetch user profiles. */
    private final UsersProfileClient usersProfileClient;

    /** Repository to query active activities of a cohort. */
    private final CourseActivityRepository courseActivityRepository;

    /** Repository to query student activity completions. */
    private final StudentActivityCompletionRepository completionRepository;

    /**
     * Default constructor for mapping without external enrichment.
     */
    public EnrollmentMapper() {
        this(null, null, null);
    }

    /**
     * Creates an EnrollmentMapper with dependencies to enrich professor names
     * and compute progress.
     *
     * @param profileClient external client to fetch user profiles
     * @param activityRepo persistence for course activities
     * @param studentCompletionRepo persistence for student activity completions
     */
    @Autowired
    public EnrollmentMapper(
            @Autowired(required = false) UsersProfileClient profileClient,
            @Autowired(required = false) CourseActivityRepository activityRepo,
            @Autowired(required = false) StudentActivityCompletionRepository studentCompletionRepo) {
        this.usersProfileClient = profileClient;
        this.courseActivityRepository = activityRepo;
        this.completionRepository = studentCompletionRepo;
    }

    /**
     * Maps an {@link Enrollment} entity to an {@link EnrollmentResponseDto}.
     *
     * @param enrollment the domain entity to map
     * @return the mapped response DTO, or null if entity is null
     */
    public EnrollmentResponseDto mapToDto(Enrollment enrollment) {
        if (enrollment == null) {
            return null;
        }

        LocalDateTime createdAt = enrollment.getCreatedDatetime() != null
                ? enrollment.getCreatedDatetime()
                : LocalDateTime.now();

        EnrollmentStatusDto statusDto = enrollment.getStatus() != null
                ? EnrollmentStatusDto.fromValue(enrollment.getStatus().name())
                : null;

        return new EnrollmentResponseDto()
                .id(enrollment.getId())
                .courseCohortId(enrollment.getCourseCohort() != null
                        ? enrollment.getCourseCohort().getId()
                        : null)
                .studentId(enrollment.getStudentId())
                .studentNumber(enrollment.getStudentNumber())
                .institutionalEmail(enrollment.getInstitutionalEmail())
                .status(statusDto)
                .enrollmentType(enrollment.getEnrollmentType())
                .finalAcademicStatus(enrollment.getFinalAcademicStatus())
                .decisionReason(enrollment.getDecisionReason())
                .active(enrollment.isActive())
                .createdAt(createdAt.atOffset(ZoneOffset.UTC));
    }

    /**
     * Maps a list of {@link Enrollment} entities to DTOs.
     *
     * @param enrollments the list of domain entities
     * @return list of mapped response DTOs
     */
    public List<EnrollmentResponseDto> mapToDtoList(List<Enrollment> enrollments) {
        if (enrollments == null) {
            return List.of();
        }
        return enrollments.stream()
                .map(this::mapToDto)
                .toList();
    }

    /**
     * Maps a page of {@link Enrollment} entities to a paginated response DTO.
     *
     * @param page the paginated domain entities
     * @return the mapped paginated response DTO
     */
    public EnrollmentPageResponseDto mapToPageResponse(Page<Enrollment> page) {
        if (page == null) {
            return new EnrollmentPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .totalElements(0L)
                    .totalPages(0);
        }

        return new EnrollmentPageResponseDto()
                .content(mapToDtoList(page.getContent()))
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps an {@link Enrollment} to {@link StudentCohortEnrollmentDto}.
     * @param enrollment domain entity
     * @return mapped DTO or null
     */
    public StudentCohortEnrollmentDto mapToStudentCohortDto(Enrollment enrollment) {
        return mapToStudentCohortDto(enrollment, new HashMap<>());
    }

    /**
     * Maps an {@link Enrollment} to {@link StudentCohortEnrollmentDto}
     * using a shared professor name cache.
     * @param enrollment domain entity
     * @param nameCache cache of professor ID to resolved full name
     * @return mapped DTO or null
     */
    public StudentCohortEnrollmentDto mapToStudentCohortDto(Enrollment enrollment, Map<UUID, String> nameCache) {
        if (enrollment == null) {
            return null;
        }

        CourseCohort cohort = enrollment.getCourseCohort();
        CourseBase base = cohort != null ? cohort.getCourseBase() : null;
        String baseName = base != null && base.getName() != null ? base.getName() : "";
        String baseDescription = resolveBaseDescription(base);
        String cohortStatus = cohort != null && cohort.getStatus() != null ? cohort.getStatus().name() : "";
        UUID cohortId = cohort != null ? cohort.getId() : null;
        LocalDate startDate = cohort != null ? cohort.getStartDate() : null;
        LocalDate endDate = cohort != null ? cohort.getEndDate() : null;
        OffsetDateTime enrolledDatetime = enrollment.getEnrolledDatetime() != null
                ? enrollment.getEnrolledDatetime().atOffset(ZoneOffset.UTC)
                : null;
        String enrollmentStatus = enrollment.getStatus() != null ? enrollment.getStatus().name() : "";
        Integer completedPct = calculateCompletedPct(enrollment, cohortId);

        return new StudentCohortEnrollmentDto()
                .enrollmentId(enrollment.getId())
                .cohortId(cohortId)
                .courseBaseName(baseName)
                .courseBaseDescription(baseDescription)
                .cohortStatus(cohortStatus)
                .startDate(startDate)
                .endDate(endDate)
                .enrollmentStatus(enrollmentStatus)
                .enrolledDatetime(enrolledDatetime)
                .professors(extractProfessors(cohort, nameCache))
                .completedPct(completedPct != null ? BigDecimal.valueOf(completedPct) : null)
                // Final academic status (system_parameter FINAL_ACADEMIC_STATUS); null until it is set.
                .condition(enrollment.getFinalAcademicStatus());
    }

    private Integer calculateCompletedPct(Enrollment enrollment, UUID cohortId) {
        if (enrollment == null || cohortId == null
                || courseActivityRepository == null || completionRepository == null) {
            return null;
        }
        long totalActivities = courseActivityRepository.countActiveActivitiesByCohort(cohortId);
        if (totalActivities == 0) {
            return 0;
        }
        long completedActivities = completionRepository.countCompletedActivitiesByEnrollment(enrollment.getId());
        int pct = (int) Math.round(((double) completedActivities / totalActivities) * PERCENTAGE_FACTOR);
        return Math.min(PERCENTAGE_FACTOR, Math.max(0, pct));
    }

    private List<CohortProfessorSummaryDto> extractProfessors(CourseCohort cohort, Map<UUID, String> nameCache) {
        if (cohort == null || cohort.getProfessors() == null) {
            return new ArrayList<>();
        }
        return cohort.getProfessors().stream()
                .filter(CourseCohortProfessor::isActive)
                .map(prof -> new CohortProfessorSummaryDto()
                        .id(prof.getProfessorId())
                        .fullName(resolveProfessorName(prof.getProfessorId(), nameCache, cohort.getOrganizationId())))
                .toList();
    }

    private String resolveProfessorName(UUID professorId, Map<UUID, String> nameCache, UUID organizationId) {
        if (usersProfileClient == null || professorId == null) {
            return null;
        }
        if (nameCache != null && nameCache.containsKey(professorId)) {
            return nameCache.get(professorId);
        }
        String resolved = null;
        try {
            Object profileObj = usersProfileClient.fetchProfile(professorId.toString(), organizationId);
            if (profileObj instanceof Map<?, ?> map) {
                resolved = extractFullName(map);
            }
        } catch (Exception ex) {
            LOGGER.debug("Could not resolve name for professor {}: {}", professorId, ex.getMessage());
        }
        if (nameCache != null) {
            nameCache.put(professorId, resolved);
        }
        return resolved;
    }

    private String extractFullName(Map<?, ?> map) {
        for (String key : List.of("fullName", "full_name", "fullNames", "full_names")) {
            Object val = map.get(key);
            if (val instanceof String s && !s.isBlank()) {
                return s.trim();
            }
        }
        String first = getString(map, "firstName", "first_name", "firstNames", "first_names");
        String last = getString(map, "lastName", "last_name", "lastNames", "last_names");
        String combined = ((first != null ? first : "") + " " + (last != null ? last : "")).trim();
        return combined.isEmpty() ? null : combined;
    }

    private String getString(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Object val = map.get(key);
            if (val != null) {
                return val.toString();
            }
        }
        return null;
    }

    private String resolveBaseDescription(CourseBase base) {
        if (base == null) {
            return "";
        }
        if (base.getShortDescription() != null) {
            return base.getShortDescription();
        }
        return base.getLongDescription() != null ? base.getLongDescription() : "";
    }

    /**
     * Maps a list of {@link Enrollment} to DTO list.
     * @param enrollments domain entities list
     * @return mapped DTO list
     */
    public List<StudentCohortEnrollmentDto> mapToStudentCohortDtoList(List<Enrollment> enrollments) {
        if (enrollments == null) {
            return List.of();
        }
        Map<UUID, String> nameCache = new HashMap<>();
        return enrollments.stream()
                .map(e -> mapToStudentCohortDto(e, nameCache))
                .toList();
    }

    /**
     * Maps a page of {@link Enrollment} entities to a paginated student cohort response DTO.
     *
     * @param page the paginated domain entities
     * @return the mapped paginated response DTO
     */
    public StudentCohortEnrollmentPageResponseDto mapToStudentCohortPageResponse(Page<Enrollment> page) {
        if (page == null) {
            return new StudentCohortEnrollmentPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .totalElements(0L)
                    .totalPages(0);
        }
        return new StudentCohortEnrollmentPageResponseDto()
                .content(mapToStudentCohortDtoList(page.getContent()))
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }
}

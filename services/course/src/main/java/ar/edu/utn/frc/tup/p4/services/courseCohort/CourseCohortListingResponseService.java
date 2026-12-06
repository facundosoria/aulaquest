package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.OrganizationCourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.mappers.CourseCohortMapper;
import ar.edu.utn.frc.tup.p4.mappers.OrganizationCourseCohortMapper;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Builds the cohort listings of a user (as admin, teacher or student) so the
 * controller never handles entities. Each call keeps the transactions of the
 * services it uses.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseCohortListingResponseService {

    /** Stable order across the pages of an organization listing. */
    private static final Sort ORGANIZATION_LISTING_ORDER =
            Sort.by(Sort.Order.desc("startDate"), Sort.Order.asc("id"));

    /** Cohort business operations. */
    private final CourseCohortService cohortService;

    /** Teaching assignments. */
    private final CourseCohortProfessorService professorService;

    /** Enrollments of a student. */
    private final StudentCohortService studentService;

    /** Maps cohorts, assignments and enrollments into listing items. */
    private final CourseCohortMapper cohortMapper;

    /** Roles of the current user. */
    private final CurrentUserProvider currentUserProvider;

    /** Maps the cohorts of an organization for service callers. */
    private final OrganizationCourseCohortMapper organizationMapper;

    /**
     * @param service cohort business operations
     * @param professors teaching assignments
     * @param students enrollments of a student
     * @param mapper cohort listing mapper
     * @param userProvider roles of the current user
     * @param orgMapper organization listing mapper
     */
    public CourseCohortListingResponseService(CourseCohortService service,
                                              CourseCohortProfessorService professors,
                                              StudentCohortService students,
                                              CourseCohortMapper mapper,
                                              CurrentUserProvider userProvider,
                                              OrganizationCourseCohortMapper orgMapper) {
        this.cohortService = service;
        this.professorService = professors;
        this.studentService = students;
        this.cohortMapper = mapper;
        this.currentUserProvider = userProvider;
        this.organizationMapper = orgMapper;
    }

    /**
     * Admin: all cohorts; staff: taught; others: taught plus enrolled, once.
     * @param userId authenticated user
     * @param status status to keep, or null
     * @param search search term to match
     * @param pageNumber requested page
     * @param pageSize requested page size
     * @return the page of cohorts
     */
    @SuppressWarnings("PMD.CognitiveComplexity")
    public CourseCohortPageResponseDto myCohorts(UUID userId, CohortStatusDto status,
                                                String search, int pageNumber, int pageSize) {
        CohortStatus cohortStatus = toStatus(status);
        String searchPattern = toSearchPattern(search);
        Pageable pageable = PageRequest.of(pageNumber, pageSize);

        if (cohortService.canReadAnyCohort()) {
            return cohortMapper.mapCohortsToPageResponse(
                    cohortService.listCohortsForAdmin(cohortStatus, searchPattern, pageable));
        }

        if (!currentUserProvider.isGestorOrProfessor()) {
            Page<CourseCohortProfessor> teaching = professorService.getCohortsForProfessor(
                    userId, cohortStatus, searchPattern, pageable);
            Page<Enrollment> mine = studentService.getCohortsForStudent(
                    userId, cohortStatus, searchPattern, pageable);
            if (!teaching.isEmpty() && mine.isEmpty()) {
                return cohortMapper.mapToPageResponse(teaching);
            }
            if (teaching.isEmpty()) {
                return cohortMapper.mapStudentEnrollmentsToPageResponse(mine);
            }
            List<CourseCohortItemResponseDto> combined = new ArrayList<>();
            Set<UUID> seenCohortIds = new HashSet<>();
            for (CourseCohortProfessor p : teaching.getContent()) {
                if (p.getCourseCohort() != null && seenCohortIds.add(p.getCourseCohort().getId())) {
                    combined.add(cohortMapper.mapToItemDto(p));
                }
            }
            for (Enrollment e : mine.getContent()) {
                if (e.getCourseCohort() != null && seenCohortIds.add(e.getCourseCohort().getId())) {
                    combined.add(cohortMapper.mapEnrollmentToItemDto(e));
                }
            }
            long total = teaching.getTotalElements() + mine.getTotalElements();
            return new CourseCohortPageResponseDto()
                    .content(combined)
                    .page(pageNumber)
                    .size(pageSize)
                    .totalElements(total)
                    .totalPages((int) Math.ceil((double) total / pageSize));
        }

        return cohortMapper.mapToPageResponse(
                professorService.getCohortsForProfessor(userId, cohortStatus, searchPattern, pageable));
    }

    /**
     * Backward-compatible overload without search.
     * @param userId authenticated user
     * @param status status to keep, or null
     * @param pageNumber requested page
     * @param pageSize requested page size
     * @return the page of cohorts
     */
    public CourseCohortPageResponseDto myCohorts(UUID userId, CohortStatusDto status, int pageNumber, int pageSize) {
        return myCohorts(userId, status, null, pageNumber, pageSize);
    }

    /**
     * @param professorId teacher whose cohorts are listed
     * @param status status to keep, or null
     * @param pageable requested page
     * @return the page of cohorts that teacher is assigned to
     */
    public CourseCohortPageResponseDto professorCohorts(UUID professorId, CohortStatusDto status,
                                                        Pageable pageable) {
        return cohortMapper.mapToPageResponse(
                professorService.getCohortsForProfessor(professorId, toStatus(status), pageable));
    }

    /**
     * Lists the non-deleted cohorts of the organization in scope, the same set
     * an ADMIN sees, for service callers. A request without an organization is
     * rejected, so it never falls back to every organization's cohorts.
     *
     * @param status status to keep, or null
     * @param pageNumber requested page
     * @param pageSize requested page size
     * @return the page of cohorts, ordered by start date descending and then by id
     */
    public OrganizationCourseCohortPageResponseDto organizationCohorts(CohortStatusDto status,
                                                                       int pageNumber, int pageSize) {
        OrganizationScope.requireCurrent();
        Pageable pageable = PageRequest.of(pageNumber, pageSize, ORGANIZATION_LISTING_ORDER);
        return organizationMapper.toPageResponse(
                cohortService.listCohortsForAdmin(toStatus(status), pageable));
    }

    private static CohortStatus toStatus(CohortStatusDto status) {
        return status != null ? CohortStatus.valueOf(status.name()) : null;
    }

    private static String toSearchPattern(String search) {
        if (search == null || search.isBlank()) {
            return null;
        }
        return "%" + search.trim().toLowerCase(java.util.Locale.ROOT) + "%";
    }
}

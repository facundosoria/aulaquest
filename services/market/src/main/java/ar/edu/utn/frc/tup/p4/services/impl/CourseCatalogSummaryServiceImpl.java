package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogSummaryView;
import ar.edu.utn.frc.tup.p4.services.CourseCatalogSummaryService;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the batched catalog summary with one grouped query. Access rules
 * mirror the catalog management endpoints: ADMIN, GESTOR and MS see every
 * course, a professor only the active cohorts they teach with read access
 * retrieved in a single batch listing (US-7373 T05).
 */
@Service
@RequiredArgsConstructor
public class CourseCatalogSummaryServiceImpl
        implements CourseCatalogSummaryService {

    /**
     * Request field of the summarized course ids.
     */
    private static final String COURSE_IDS = "courseIds";

    /**
     * Logger instance.
     */
    private static final Logger LOGGER =
            LoggerFactory.getLogger(CourseCatalogSummaryServiceImpl.class);

    /**
     * Roles that see every requested course without an assignment check.
     */
    private static final Set<UserRole> ADMINISTRATIVE_ROLES =
            Set.copyOf(EnumSet.of(UserRole.ADMIN, UserRole.GESTOR, UserRole.MS));

    /**
     * Roles allowed to read catalog summaries.
     */
    private static final Set<UserRole> READER_ROLES =
            Set.copyOf(EnumSet.of(UserRole.PROFESSOR, UserRole.ADMIN, UserRole.GESTOR, UserRole.MS));

    /**
     * Repository for course catalog offerings.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Client for querying professor cohort assignments and status (US-7373 T05).
     */
    private final CourseCohortClient courseCohortClient;

    /**
     * Service for verifying that course markets are enabled (US-7362).
     */
    private final CourseMarketAvailabilityService courseMarketAvailabilityService;

    /**
     * Clock used to tell published offers from expired ones.
     */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<CourseCatalogSummaryDto> getCatalogSummaries(
            UUID organizationId,
            List<String> courseIds,
            String userId,
            Set<UserRole> roles
    ) {
        List<String> requested = normalizeCourseIds(courseIds);
        LOGGER.info("Summarizing catalogs: courses={}, userId={}",
                requested.size(), userId);

        validateRole(userId, roles);
        List<String> visible = visibleCourses(requested, userId, roles);
        if (visible.isEmpty()) {
            return List.of();
        }

        Map<String, CourseCatalogSummaryView> rowsByCourse = new HashMap<>();
        List<CourseCatalogSummaryView> rows = offerRepository
                .summarizeByCourseIds(organizationId, visible, LocalDateTime.now(clock));
        for (CourseCatalogSummaryView row : rows) {
            rowsByCourse.put(row.getCourseId(), row);
        }
        return visible.stream()
                .map(courseId -> toDto(courseId, rowsByCourse.get(courseId)))
                .toList();
    }

    /**
     * Trims, drops blanks and de-duplicates the course IDs, keeping order.
     *
     * @param courseIds raw course IDs from the request
     * @return distinct course IDs to summarize
     * @throws InvalidRequestException when no ID is left or more than
     *     {@link #MAX_COURSE_IDS} are requested
     */
    private static List<String> normalizeCourseIds(List<String> courseIds) {
        Set<String> distinct = new LinkedHashSet<>();
        if (courseIds != null) {
            for (String courseId : courseIds) {
                if (courseId != null && !courseId.isBlank()) {
                    distinct.add(courseId.trim());
                }
            }
        }
        if (distinct.isEmpty()) {
            throw new InvalidRequestException(COURSE_IDS,
                    "Debe indicar al menos un curso en courseIds.", MarketErrorCode.VALIDATION_REQUIRED, Map.of());
        }
        if (distinct.size() > MAX_COURSE_IDS) {
            throw new InvalidRequestException(COURSE_IDS, "No se pueden resumir más de "
                    + MAX_COURSE_IDS + " cursos por solicitud.", MarketErrorCode.VALIDATION_TOO_LONG,
                    MarketException.params("max", MAX_COURSE_IDS));
        }
        return List.copyOf(distinct);
    }

    /**
     * Rejects principals that hold no catalog reader role. An empty role set
     * (for example from a missing or blank roles header) is rejected too, as
     * in the management endpoints (US-5214 T02).
     *
     * @param userId user identifier, only for logging
     * @param roles roles of the authenticated principal
     */
    private static void validateRole(String userId, Set<UserRole> roles) {
        if (UserRole.hasAny(roles, READER_ROLES)) {
            return;
        }
        LOGGER.warn("Access denied: User {} with roles {} cannot read "
                + "catalog summaries", userId, roles);
        throw new ProfessorNotAssignedToCourseException(
                "Usuario no posee rol de docente para consultar vitrinas");
    }

    /**
     * Keeps the courses the user may see and whose market is enabled (US-7362):
     * all enabled courses for administrative roles (ADMIN, GESTOR and a service
     * with {@code MS}), active cohorts assigned as professor for a professor
     * (via {@link CourseCohortClient#listProfessorCohorts}, US-7373 T05), and
     * none when the Gateway sent no user for a non-administrative role (fail
     * closed). An administrative role with a blank user id is denied, so it
     * cannot turn a blank {@code X-User-Id} into access (US-5214 T05).
     *
     * @param requested normalized course IDs
     * @param userId requesting user ID
     * @param roles roles of the authenticated principal
     * @return visible course IDs with enabled markets, in request order
     */
    private List<String> visibleCourses(
            List<String> requested,
            String userId,
            Set<UserRole> roles
    ) {
        if (UserRole.hasAny(roles, ADMINISTRATIVE_ROLES)) {
            if (userId == null || userId.isBlank()) {
                LOGGER.warn("Access denied: no user id for an administrative catalog summary");
                throw new ProfessorNotAssignedToCourseException(
                        "Usuario no posee rol de docente para consultar vitrinas");
            }
            return requested.stream()
                    .filter(id -> courseMarketAvailabilityService.isEnabled(id, userId))
                    .toList();
        }
        if (userId == null || userId.isBlank()) {
            LOGGER.warn("Catalog summary without a user id for roles {}", roles);
            return List.of();
        }
        List<CourseCohortItemResponseDto> cohorts =
                courseCohortClient.listProfessorCohorts(userId);
        if (cohorts == null || cohorts.isEmpty()) {
            return List.of();
        }
        Set<String> visibleCourseIds = cohorts.stream()
                .filter(ProfessorCohortRule::isValidProfessorCohort)
                .map(CourseCohortItemResponseDto::id)
                .collect(Collectors.toSet());
        return requested.stream()
                .filter(visibleCourseIds::contains)
                .toList();
    }

    /**
     * Maps an aggregated row; a course without offers gets zeroed figures.
     *
     * @param courseId course cohort identifier
     * @param row aggregated figures, or null when the course has no offers
     * @return catalog summary DTO
     */
    private static CourseCatalogSummaryDto toDto(
            String courseId,
            CourseCatalogSummaryView row
    ) {
        if (row == null) {
            return CourseCatalogSummaryDto.builder().courseId(courseId).build();
        }
        return CourseCatalogSummaryDto.builder()
                .courseId(courseId)
                .activeOffers(orZero(row.getActiveOffers()))
                .inactiveOffers(orZero(row.getInactiveOffers()))
                .lastUpdatedAt(row.getLastUpdatedAt())
                .build();
    }

    /**
     * Unboxes an aggregate count, treating null as zero.
     *
     * @param count aggregate count
     * @return the count, or zero
     */
    private static long orZero(Long count) {
        return count == null ? 0L : count;
    }
}

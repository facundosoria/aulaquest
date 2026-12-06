package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Batched catalog summary of several course cohorts, for the cohort cards
 * of the marketplace cohort picker.
 */
public interface CourseCatalogSummaryService {

    /**
     * Maximum number of distinct course IDs accepted by one request.
     */
    int MAX_COURSE_IDS = 50;

    /**
     * Summarizes the catalog of several course cohorts in a single call.
     * Courses with a disabled market (cohort not {@code ACTIVE}) are
     * excluded from the summary (US-7362). Administrators, managers and
     * services with {@code MS} see every requested course that is enabled;
     * a professor only sees enabled courses they teach, the rest are left out.
     *
     * @param organizationId organization of the caller
     * @param courseIds course cohort identifiers, at most
     *     {@link #MAX_COURSE_IDS} distinct ones
     * @param userId requesting user ID from Gateway
     * @param roles roles of the authenticated principal (US-5214 T05)
     * @return one summary per visible course, in request order, zeroed for
     *     courses without offers
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *     when Cursos is unavailable for any of the requested courses
     */
    List<CourseCatalogSummaryDto> getCatalogSummaries(
            UUID organizationId,
            List<String> courseIds,
            String userId,
            Set<UserRole> roles
    );
}

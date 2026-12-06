package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Sales summary of a course marketplace for its professor.
 */
public interface CourseSalesSummaryService {

    /**
     * Summarizes what was sold in a course over a period. A period without
     * purchases gives an all-zero summary, not an error.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param from first day of the period (inclusive), or null for no lower bound
     * @param to last day of the period (inclusive), or null for no upper bound
     * @param userId requesting user ID from Gateway
     * @param roles roles of the authenticated principal (US-5214 T05)
     * @return the sales summary of the course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException
     *     when {@code from} is after {@code to}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException
     *     when the user does not teach the course
     */
    CourseSalesSummaryDto getSalesSummary(UUID organizationId, String courseId, LocalDate from, LocalDate to,
            String userId, Set<UserRole> roles);
}

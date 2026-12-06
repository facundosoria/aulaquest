package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.sales.PlatformSalesSummaryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Sales summary of every course marketplace, for the global dashboard
 * (issue #272).
 */
public interface PlatformSalesSummaryService {

    /**
     * Summarizes what was sold in every course over a period. Its totals are the sum
     * of the course summaries in the caller's organization for the same period. A
     * period without closed purchases gives zero counters with status {@code NO_DATA}.
     *
     * @param organizationId organization whose courses are summarized
     * @param from first day of the period (inclusive), or null for no lower bound
     * @param to last day of the period (inclusive), or null for no upper bound
     * @param userId requesting user ID from Gateway
     * @param roles roles of the authenticated principal
     * @return the sales summary of the platform
     * @throws ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException
     *     when {@code from} is after {@code to}
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException
     *     when the user is neither ADMIN nor GESTOR, or has no user id
     */
    PlatformSalesSummaryDto getSalesSummary(UUID organizationId, LocalDate from, LocalDate to,
            String userId, Set<UserRole> roles);
}

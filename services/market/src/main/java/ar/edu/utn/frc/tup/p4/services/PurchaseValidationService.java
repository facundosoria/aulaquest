package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;

import java.util.UUID;

/**
 * Service providing pre-purchase validations for marketplace orders.
 *
 * <p>Ensures that the student belongs to the course cohort, that a life
 * purchase stays within the life cap, and that AI credits offers have
 * a linked capacity pool, prior to publishing any events to
 * Kafka or reserving funds/stock.</p>
 */
public interface PurchaseValidationService {

    /**
     * Validates that a student is actively enrolled in the specified course cohort
     * before allowing a purchase to proceed: {@code role = STUDENT} with
     * {@code can_read = true} (US-7369).
     *
     * @param courseId identifier of the course cohort
     * @param studentId identifier of the student requesting the purchase
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException
     *         if the course market is not enabled (US-7362)
     * @throws ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException
     *         if the student is not enrolled
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException
     *         if the courses service is unreachable or times out
     */
    void validateStudentCanPurchase(String courseId, String studentId);

    /**
     * Validates, before the hold, that a life purchase fits under the life
     * cap (PAR-12, US-6268 T02): at most
     * {@code max(0, maxLives - currentLives - livesInFlight)} lives, where
     * {@code livesInFlight} are the student's non-terminal life orders. An
     * offer granting more lives than fit is rejected. Preventive only:
     * Accounting still truncates, and two concurrent requests read before
     * either persists can both pass. Without an Accounting account the check
     * is skipped (the hold is rejected with {@code ACCOUNT_NOT_FOUND}).
     *
     * @param organizationId organization of the purchase
     * @param courseId course cohort, the same one the hold uses
     * @param studentId student requesting the purchase
     * @param requestedLives lives the offer grants, at least 1
     * @throws ar.edu.utn.frc.tup.p4.exceptions.LifeCapReachedException
     *         if the purchase would exceed the life cap
     * @throws ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException
     *         if Accounting cannot be queried
     */
    void validateLifeCap(UUID organizationId, String courseId, String studentId, int requestedLives);

    /**
     * Validates that an AI credits offer has a valid linked capacity pool
     * before allowing purchase. Rejects purchase if capacity_pool_id is null.
     *
     * @param offer the catalog offer being purchased
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferInactiveException
     *         if the offer is AI_CREDITS without a linked capacity pool
     */
    void validateCapacityPool(CourseCatalogOfferEntity offer);
}

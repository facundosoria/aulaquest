package ar.edu.utn.frc.tup.p4.dtos.orderholds;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Domain request to create a coin hold synchronously in Accounting.
 *
 * @param organizationId organization tenant identifier
 * @param courseId course identifier
 * @param requestId idempotency key
 * @param studentId student identifier
 * @param orderId order identifier
 * @param orderType order type, defaults to {@code DIRECT_PURCHASE}
 * @param amount coins to hold
 * @param offerId optional catalog offer identifier
 * @param creditsQuantity optional AI credits quantity
 */
public record OrderHoldCreateRequest(
        UUID organizationId,
        String courseId,
        UUID requestId,
        String studentId,
        UUID orderId,
        String orderType,
        BigDecimal amount,
        String offerId,
        Integer creditsQuantity
) {

    /**
     * Convenience constructor with default order type and without optional
     * catalog/credits fields.
     *
     * @param targetOrganizationId organization tenant identifier
     * @param targetCourseId course identifier
     * @param clientRequestId idempotency key
     * @param orderStudentId student identifier
     * @param targetOrderId order identifier
     * @param holdAmount coins to hold
     */
    public OrderHoldCreateRequest(UUID targetOrganizationId, String targetCourseId, UUID clientRequestId,
                                  String orderStudentId, UUID targetOrderId, BigDecimal holdAmount) {
        this(targetOrganizationId, targetCourseId, clientRequestId, orderStudentId, targetOrderId,
                "DIRECT_PURCHASE", holdAmount, null, null);
    }
}

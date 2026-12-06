package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.ChestPurchaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;

import java.util.UUID;

/**
 * Buying a chest of the course (US-12004 T04 / Task #12019).
 */
public interface ChestPurchaseService {

    /**
     * Creates the chest order at most once per idempotency key: checks the
     * student, draws the prize and saves it with the order in one
     * transaction, then requests the hold for the chest price. A retry with
     * the same key returns the stored order without drawing again.
     *
     * @param organizationId organization of the caller
     * @param courseId course cohort identifier
     * @param studentId requester id from {@code X-User-Id}
     * @param chestId the chest to buy
     * @param request the purchase payload
     * @return the accepted order, without its prize
     */
    PurchaseOrderResponseDto createOrder(UUID organizationId, String courseId, String studentId, Long chestId,
                                         ChestPurchaseRequestDto request);
}

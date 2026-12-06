package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import java.util.UUID;

/**
 * Service orchestrating the cancellation of an in-progress purchase order
 * requested by the owning student (US-9733).
 */
public interface OrderCancellationService {

    /**
     * Cancels an in-progress order owned by the specified student, applying
     * state-dependent compensations.
     *
     * @param organizationId organization of the caller
     * @param orderId identifier of the order to cancel
     * @param studentId identifier of the authenticated student
     * @return order detail DTO of the cancelled order
     * @throws ar.edu.utn.frc.tup.p4.exceptions.OrderNotFoundException when the order
     *         does not exist or does not belong to the student
     * @throws ar.edu.utn.frc.tup.p4.exceptions.OrderNotCancellableException when the
     *         order is in a non-cancellable state
     * @throws ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException when the
     *         student is no longer a student of the order's course
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException when the
     *         market of the order's course is not enabled
     */
    OrderDetailDto cancelOrder(UUID organizationId, Long orderId, String studentId);
}

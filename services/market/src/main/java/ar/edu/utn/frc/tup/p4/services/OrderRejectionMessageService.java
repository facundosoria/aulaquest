package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.orders.OrderRejectionDto;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;

/**
 * Resolves a typed {@link OrderRejectionReason} into the immutable seam
 * value a future consumer (SSE terminal frame or 422 body) embeds
 * unchanged.
 */
public interface OrderRejectionMessageService {

    /**
     * Resolves a rejection reason into its student-facing Spanish message.
     *
     * @param reason typed rejection reason to resolve
     * @return seam value carrying the reason and its resolved message
     * @throws NullPointerException if reason is null
     */
    OrderRejectionDto resolve(OrderRejectionReason reason);
}

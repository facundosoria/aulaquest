package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldConfirmRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.orderholds.OrderHoldResult;

/**
 * Synchronous client port to create and confirm coin holds of orders
 * in Accounting.
 */
public interface OrderHoldSyncClient {

    /**
     * Requests the creation of a coin hold in Accounting.
     *
     * @param request creation request
     * @return result distinguishing granted, rejected, or unknown
     */
    OrderHoldResult createHold(OrderHoldCreateRequest request);

    /**
     * Confirms an existing coin hold in Accounting.
     *
     * @param request confirmation request
     * @return result distinguishing confirmed, rejected, or unknown
     */
    OrderHoldResult confirmHold(OrderHoldConfirmRequest request);
}

package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.services.OfferStockService;
import ar.edu.utn.frc.tup.p4.services.PurchaseNoticeService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Side effects of closing a purchase without completing it (US-1051 T02):
 * it gives back the reserved stock unit and writes the
 * {@code PURCHASE_FAILED} notice, both in the caller's transaction.
 * Shared by {@link OrderHoldServiceImpl} and
 * {@link OrderItemProvisionServiceImpl}, which close an order rejected,
 * expired or cancelled for a failed delivery; it replaces their direct
 * {@link OfferStockService} dependency, keeping both constructors under
 * Checkstyle's 7-parameter cap.
 */
@Component
@RequiredArgsConstructor
public class OrderClosureEffects {

    /**
     * Service releasing a finite-stock offer's reserved unit.
     */
    private final OfferStockService offerStockService;

    /**
     * Service writing the purchase outcome notice.
     */
    private final PurchaseNoticeService purchaseNoticeService;

    /**
     * Applies the effects of an order that just ended without completing:
     * releases its reserved stock unit, if any (a {@code null}
     * {@code stockReservationId} means the offer was unlimited or no unit
     * was reserved), and writes the failure notice.
     *
     * @param order the order that just reached its final state
     */
    public void closeUnsuccessfully(OrderEntity order) {
        if (order.getStockReservationId() != null) {
            offerStockService.release(order.getOfferId());
        }
        purchaseNoticeService.noticeFailed(order);
    }
}

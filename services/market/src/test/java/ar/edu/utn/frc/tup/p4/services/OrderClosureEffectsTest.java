package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.impl.OrderClosureEffects;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link OrderClosureEffects} (US-1051 T02): closing an
 * order without completing it releases its reserved stock unit, if any,
 * and writes the failure notice.
 */
@ExtendWith(MockitoExtension.class)
class OrderClosureEffectsTest {

    private static final Long OFFER_ID = 7L;

    @Mock
    private OfferStockService offerStockService;

    @Mock
    private PurchaseNoticeService purchaseNoticeService;

    private OrderClosureEffects closureEffects;

    @BeforeEach
    void setUp() {
        closureEffects = new OrderClosureEffects(offerStockService, purchaseNoticeService);
    }

    @Test
    @DisplayName("closeUnsuccessfully: an order with a stock reservation releases it and writes the notice")
    void closeUnsuccessfully_shouldReleaseStockAndNotice_whenStockWasReserved() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(42L).offerId(OFFER_ID).status(OrderStatus.EXPIRED)
                .stockReservationId("stk-1").build();

        closureEffects.closeUnsuccessfully(order);

        InOrder inOrder = inOrder(offerStockService, purchaseNoticeService);
        inOrder.verify(offerStockService).release(OFFER_ID);
        inOrder.verify(purchaseNoticeService).noticeFailed(order);
    }

    @Test
    @DisplayName("closeUnsuccessfully: an order without a stock reservation only writes the notice")
    void closeUnsuccessfully_shouldOnlyNotice_whenNoStockWasReserved() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(42L).offerId(OFFER_ID).status(OrderStatus.EXPIRED).build();

        closureEffects.closeUnsuccessfully(order);

        verify(offerStockService, never()).release(any());
        verify(purchaseNoticeService).noticeFailed(order);
    }
}

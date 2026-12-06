package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * When the drawn prize of a chest order is shown (US-12004 T04, CA6): the
 * student sees it only once the opening is over ({@code CONFIRMED}), so the
 * frontend cannot peek at it and cancel; a privileged reader of the stream
 * ({@code ADMIN}, {@code GESTOR}, {@code MS}) sees it in any status. A failed
 * opening never shows it to the student.
 */
@Component
@RequiredArgsConstructor
public class ChestOrderPrizeView {

    /**
     * Stored draw of a chest order.
     */
    private final ChestOrderPrizes chestOrderPrizes;

    /**
     * The prize the reader may see.
     *
     * @param order any order
     * @param privileged whether the reader has a privileged role
     * @return the drawn prize, or {@code null} for a direct order, a hidden
     *         prize or a missing draw
     */
    public OrderChestRewardDto visiblePrize(OrderEntity order, boolean privileged) {
        if (order.getOrderKind() != OrderKind.CHEST) {
            return null;
        }
        if (!privileged && order.getStatus() != OrderStatus.CONFIRMED) {
            return null;
        }
        return chestOrderPrizes.drawOf(order).map(OrderChestRewardDto::fromEntity).orElse(null);
    }
}

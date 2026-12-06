package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The stored draw of a chest order (US-12004 T04 / Task #12019): every saga
 * step and read that needs the prize of a chest order reads it here, never
 * from an offer, so nothing after the creation can draw again (DEC-032).
 */
@Component
@RequiredArgsConstructor
public class ChestOrderPrizes {

    /**
     * Stored draws, one per chest order.
     */
    private final ChestOrderDrawRepository drawRepository;

    /**
     * The draw of an order.
     *
     * @param order any order
     * @return its draw, or empty for a direct order or a chest order whose
     *         draw is missing
     */
    public Optional<ChestOrderDrawEntity> drawOf(OrderEntity order) {
        if (order.getOrderKind() != OrderKind.CHEST) {
            return Optional.empty();
        }
        return drawRepository.findByOrganizationIdAndOrderId(order.getOrganizationId(), order.getId());
    }
}

package ar.edu.utn.frc.tup.p4.dtos.order;

import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;

import java.util.Objects;

/**
 * What a purchase buys (US-12004 T04): a catalog offer ({@link OrderKind#DIRECT})
 * or a chest ({@link OrderKind#CHEST}), with its identifier.
 *
 * @param kind kind of order the purchase creates
 * @param id identifier of the offer or of the chest
 */
public record PurchaseTarget(OrderKind kind, Long id) {

    /**
     * Validates that the kind is present.
     *
     * @param kind kind of order the purchase creates
     * @param id identifier of the offer or of the chest
     */
    public PurchaseTarget {
        Objects.requireNonNull(kind, "kind must not be null");
    }

    /**
     * Target of a direct purchase.
     *
     * @param offerId identifier of the catalog offer
     * @return the offer target
     */
    public static PurchaseTarget offer(Long offerId) {
        return new PurchaseTarget(OrderKind.DIRECT, offerId);
    }

    /**
     * Target of a chest purchase.
     *
     * @param chestId identifier of the chest
     * @return the chest target
     */
    public static PurchaseTarget chest(Long chestId) {
        return new PurchaseTarget(OrderKind.CHEST, chestId);
    }
}

package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * Invariant of the purchase saga: an order belongs to the organization of the
 * offer it buys, because it takes it from that offer when it is created. The
 * saga reads the offer by the id the order stores, so it checks the invariant
 * before an effect leaves Mercado with data of both.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class OrderOfferGuard {

    /**
     * Requires the order and its offer to belong to the same organization.
     *
     * @param order the order of the saga
     * @param offer the offer the order buys
     * @throws IllegalStateException when they belong to different organizations
     */
    static void requireSameOrganization(OrderEntity order, CourseCatalogOfferEntity offer) {
        if (!Objects.equals(order.getOrganizationId(), offer.getOrganizationId())) {
            throw new IllegalStateException(String.format(
                    "Order %d and its offer %d belong to different organizations", order.getId(), offer.getId()));
        }
    }
}

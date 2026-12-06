package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;

import java.util.Optional;

/**
 * Reserves and releases stock for finite-stock catalog offers (`sdd-verify`
 * gap closure, US-138 T03 DoD): "if the offer has finite stock, reserve the
 * stock before requesting the coin hold". Unlimited-stock offers
 * ({@code availableStock == null}) never touch the database through this
 * service.
 */
public interface OfferStockService {

    /**
     * Reserves one unit of stock for {@code offer} when it has finite stock,
     * inside the caller's already-open transaction (TX1). A {@code null}
     * {@code availableStock} means unlimited availability and is a no-op.
     *
     * @param offer the resolved, already-gated catalog offer
     * @return {@link Optional#empty()} for an unlimited-stock offer, or the
     *     generated reservation id when the offer is finite and stock was
     *     successfully reserved
     * @throws ar.edu.utn.frc.tup.p4.exceptions.CatalogOfferOutOfStockException
     *         when the offer is finite and the atomic reservation affects zero
     *         rows (no stock left)
     */
    Optional<String> reserveIfFinite(CourseCatalogOfferEntity offer);

    /**
     * Releases one previously reserved unit of stock back to the offer,
     * inside the caller's already-open transaction (TX3). Unconditional: the
     * caller only invokes this when it already knows the order being
     * rejected or expired holds a reservation.
     *
     * @param offerId identifier of the offer that owns the reservation
     */
    void release(Long offerId);
}

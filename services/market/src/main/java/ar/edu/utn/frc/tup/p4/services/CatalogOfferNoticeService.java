package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;

import java.util.Set;

/**
 * Writes the offer notices of US-1052 to the outbox (T02, DEC-018).
 *
 * <p>Both methods must run inside the transaction that created or
 * reactivated the offer, so a rollback leaves no notice. A notice is written
 * only when the acting user has the {@code PROFESSOR} role (even alongside
 * other roles), the offer is active and its publication has not expired;
 * otherwise nothing is written.</p>
 */
public interface CatalogOfferNoticeService {

    /**
     * Writes {@code CATALOG_OFFER_PUBLISHED} for a just-created offer.
     *
     * @param offer the persisted offer
     * @param actorRoles roles of the user who created it
     */
    void noticePublished(CourseCatalogOfferEntity offer, Set<UserRole> actorRoles);

    /**
     * Writes {@code CATALOG_OFFER_REACTIVATED} when the offer went from
     * paused to active.
     *
     * @param offer the persisted offer, after the change
     * @param wasActive whether the offer was active before the change
     * @param actorRoles roles of the user who changed it
     */
    void noticeReactivated(CourseCatalogOfferEntity offer, boolean wasActive, Set<UserRole> actorRoles);
}

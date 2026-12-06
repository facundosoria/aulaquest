package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;

import java.time.LocalDateTime;

import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.earliest;
import static ar.edu.utn.frc.tup.p4.services.impl.OfferPublicationTimeline.ownDeadline;

/**
 * Read-only availability of a catalog offer against the current cohort
 * cutoff (Task #9331, decision 19). Nothing is written: the storefront and
 * the purchase, including its locked check, only decide.
 */
final class OfferPublicationAvailability {

    /**
     * Not instantiable: static helpers only.
     */
    private OfferPublicationAvailability() {
        // Utility class.
    }

    /**
     * Earliest of the own deadline, the stored and the current cutoff.
     *
     * @param offer offer to inspect
     * @param cutoff current cohort cutoff, null when unknown
     * @return effective deadline, or null when nothing limits the offer
     */
    static LocalDateTime effectiveDeadline(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        return earliest(ownDeadline(offer), earliest(offer.getPublicationCohortCutoffAt(), cutoff));
    }

    /**
     * Whether the offer is expired for good at the given instant.
     *
     * @param offer offer to inspect
     * @param cutoff current cohort cutoff, null when unknown
     * @param now evaluation instant
     * @return true when marked or past its effective deadline
     */
    static boolean isExpired(CourseCatalogOfferEntity offer, LocalDateTime cutoff, LocalDateTime now) {
        if (offer.getPublicationExpiredAt() != null) {
            return true;
        }
        LocalDateTime deadline = effectiveDeadline(offer, cutoff);
        return deadline != null && !deadline.isAfter(now);
    }

    /**
     * Whether a student may see and buy the offer at the given instant.
     *
     * @param offer offer to inspect
     * @param cutoff current cohort cutoff, null when unknown
     * @param now evaluation instant
     * @return true when active, not deleted and not expired
     */
    static boolean isAvailable(CourseCatalogOfferEntity offer, LocalDateTime cutoff, LocalDateTime now) {
        return offer.isEffectivelyActive() && !isExpired(offer, cutoff, now);
    }

    /**
     * Deadline shown to students: the effective one while the offer is
     * active, the stored value otherwise.
     *
     * @param offer offer to show
     * @param cutoff current cohort cutoff, null when unknown
     * @return deadline for the storefront, or null
     */
    static LocalDateTime shownDeadline(CourseCatalogOfferEntity offer, LocalDateTime cutoff) {
        if (!offer.isEffectivelyActive()) {
            return offer.getPublicationExpiresAt();
        }
        return earliest(offer.getPublicationExpiresAt(), effectiveDeadline(offer, cutoff));
    }
}

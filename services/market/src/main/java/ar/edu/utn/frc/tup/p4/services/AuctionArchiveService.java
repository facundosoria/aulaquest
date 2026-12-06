package ar.edu.utn.frc.tup.p4.services;

import java.util.UUID;

/**
 * Reaction of auctions to an archived course cohort (US-8398 T02, DEC-014).
 */
public interface AuctionArchiveService {

    /**
     * Cancels the draft, scheduled and open auctions of an archived cohort,
     * and requests one {@code AUCTION_CANCELLED} release per bidder of each
     * open one. Drafts and scheduled auctions hold no coins and never opened,
     * so they only change state and no student is notified (issue #357,
     * which settles the US-8398 "Pendiente"). A settling auction ends by what
     * happened first (Task #14266): before or after a failed winner charge it
     * is cancelled and every bid released; with the charge in flight it is
     * marked {@code cancel_pending}; once the charge won it is left to settle.
     * Runs inside the caller's transaction, together with
     * the event dedupe, so a repeated event changes nothing.
     *
     * @param organizationId organization the event is processed under; only its
     *     auctions are touched
     * @param courseId identifier of the archived course cohort
     * @return number of auctions cancelled (a flagged one is not counted)
     */
    int cancelAuctionsOnCohortArchived(UUID organizationId, String courseId);
}

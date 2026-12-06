package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;

import java.util.List;

/**
 * Domain port recording the auction notices to Notificaciones inside the
 * caller's active transaction (US-8395 / Task-11471), so a notice exists if
 * and only if the change it announces committed.
 *
 * <p>Every notice names its business fact with a unique key and derives its
 * {@code event_id} from it: announcing the same fact again (a replayed
 * answer, a sweep that runs twice, a restart) writes nothing. It never calls
 * a remote service; the students of a course for an opening are resolved
 * later by the notice dispatcher.</p>
 */
public interface AuctionNoticePublisher {

    /**
     * Records the opening of an auction that just became {@code OPEN}.
     *
     * @param auction the opened auction, already persisted
     */
    void opened(AuctionEntity auction);

    /**
     * Announces to the displaced bidders that a confirmed revision of another
     * bid took the lead. The caller only reports bids the visible standings
     * moved from {@code ACTIVE} to {@code OUTBID}, so a pending create or
     * increase, a blind auction and the sealed final phase never reach it.
     *
     * @param auction    auction of the bids
     * @param displaced  bids that stopped leading
     * @param revisionId audited revision that produced the new leader
     */
    void outbid(AuctionEntity auction, List<AuctionBidEntity> displaced, Long revisionId);

    /**
     * Announces the final result of an auction that is {@code MARKED_DESERTED},
     * or {@code CLOSED} with every settlement step confirmed. Any other state,
     * or a step still pending, writes nothing.
     *
     * @param auction auction in its final state
     */
    void closed(AuctionEntity auction);

    /**
     * Announces the cancellation of an auction that had opened. An auction
     * cancelled before opening was never announced and writes nothing.
     *
     * @param auction cancelled auction
     * @param cause   why it was cancelled
     */
    void cancelled(AuctionEntity auction, AuctionCancelCause cause);
}

package ar.edu.utn.frc.tup.p4.services;

/**
 * Background side of the auction notices (US-8395 / Task-11471), run by
 * {@code AuctionNoticeDispatchJob}.
 */
public interface AuctionNoticeDispatchService {

    /**
     * Resolves the students of the course of each pending opening notice and
     * writes its outbox row, one notice per transaction. A Cursos failure
     * leaves the notice pending for the next tick, up to the maximum attempts;
     * a partial recipient list is never published.
     */
    void dispatchPendingNotices();

    /**
     * Announces the auctions whose terminal state is committed: the results
     * ({@code MARKED_DESERTED}, and {@code CLOSED} from the settlement
     * closing) and any cancellation without its own notice. This recovers
     * older terminal states; current writers persist their notice and outbox
     * in the terminal transaction. Each auction is locked, re-read and
     * announced once, only when its result is final.
     */
    void announceTerminalAuctions();
}

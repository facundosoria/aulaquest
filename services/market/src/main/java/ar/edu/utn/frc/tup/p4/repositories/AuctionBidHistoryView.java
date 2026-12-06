package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One confirmed bid revision of an auction, with the state of its bid. */
public interface AuctionBidHistoryView {

    /**
     * Identity of the revision.
     * @return revision id
     */
    Long getRevisionId();

    /**
     * Bidding student.
     * @return student id
     */
    String getStudentId();

    /**
     * Confirmed total of the revision.
     * @return coins held for the bid at that moment
     */
    BigDecimal getAmount();

    /**
     * Moment the total was confirmed.
     * @return confirmation time
     */
    LocalDateTime getPlacedAt();

    /**
     * Sequence of the revision within its bid.
     * @return revision sequence
     */
    Long getRevisionSequence();

    /**
     * Greatest sequence of the bid, to tell the current revision.
     * @return latest revision sequence of the bid
     */
    Long getLatestSequence();

    /**
     * Current state of the bid.
     * @return bid status
     */
    AuctionBidStatus getBidStatus();

    /**
     * Moment the bid was withdrawn.
     * @return withdrawal time, or {@code null}
     */
    LocalDateTime getWithdrawnAt();
}

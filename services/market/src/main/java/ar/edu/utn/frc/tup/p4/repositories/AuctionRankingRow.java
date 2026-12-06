package ar.edu.utn.frc.tup.p4.repositories;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Current bid of one student on an auction, read by
 * {@link AuctionBidRepository#findRankingRows}: one row per student.
 */
public interface AuctionRankingRow {

    /**
     * Internal identity, never exposed on the wire.
     * @return bid identity used to order the resolved winner
     */
    Long getBidId();

    /**
     * Bidding student.
     *
     * @return student id
     */
    String getStudentId();

    /**
     * Confirmed total of the bid.
     *
     * @return coins held for the bid
     */
    BigDecimal getAmount();

    /**
     * Moment the current total was confirmed: the latest revision, or the
     * creation of a bid without audited revisions.
     *
     * @return confirmation time
     */
    LocalDateTime getPlacedAt();
}

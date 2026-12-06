package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/** Immutable audit row for one confirmed total of an auction bid. */
@Entity
@Table(name = "auction_bid_revisions", uniqueConstraints = {
        @UniqueConstraint(name = AuctionBidRevisionEntity.SEQUENCE_CONSTRAINT,
                columnNames = {"bid_id", "revision_sequence"}),
        @UniqueConstraint(name = AuctionBidRevisionEntity.ATTEMPT_CONSTRAINT,
                columnNames = "originating_attempt_id")
}, indexes = @Index(name = AuctionBidRevisionEntity.AUCTION_CONFIRMED_INDEX,
        columnList = "auction_id, confirmed_at"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionBidRevisionEntity {

    /** Unique revision sequence within a bid. */
    public static final String SEQUENCE_CONSTRAINT = "uk_auction_bid_revision_sequence";

    /** One audit revision per confirmed attempt. */
    public static final String ATTEMPT_CONSTRAINT = "uk_auction_bid_revision_attempt";

    /** Serves the frozen best bid: the auction, then the confirmation time. */
    public static final String AUCTION_CONFIRMED_INDEX = "idx_auction_bid_revision_auction_confirmed";

    /** Persistence identity. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Organization of the revision: the one of its auction. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Confirmed bid aggregate. */
    @Column(name = "bid_id", nullable = false, updatable = false)
    private Long bidId;

    /** Auction copied for referential validation and audit reads. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Request whose confirmation produced this audit row. */
    @Column(name = "originating_attempt_id", nullable = false, updatable = false)
    private Long originatingAttemptId;

    /** Monotonic sequence within the bid. */
    @Column(name = "revision_sequence", nullable = false, updatable = false)
    private Long revisionSequence;

    /** Confirmed total amount, never a delta. */
    @Column(name = "confirmed_total_amount", nullable = false, updatable = false,
            precision = AuctionBidEntity.AMOUNT_PRECISION, scale = AuctionBidEntity.AMOUNT_SCALE)
    private BigDecimal confirmedTotalAmount;

    /** Time the external confirmation was applied. */
    @Column(name = "confirmed_at", nullable = false, updatable = false)
    private LocalDateTime confirmedAt;

    /**
     * Creates one append-only confirmed revision.
     * @param organizationId organization of the auction
     * @param bidId confirmed bid identifier
     * @param auctionId auction identifier
     * @param originatingAttemptId originating request identifier
     * @param revisionSequence positive sequence within the bid
     * @param confirmedTotalAmount positive confirmed total
     * @param confirmedAt confirmation time
     * @return a new revision
     */
    public static AuctionBidRevisionEntity confirmed(UUID organizationId, Long bidId, UUID auctionId,
                                                      Long originatingAttemptId, Long revisionSequence,
                                                      BigDecimal confirmedTotalAmount, LocalDateTime confirmedAt) {
        require(organizationId != null, "A bid revision requires its organization");
        require(bidId != null, "A bid revision requires its bid");
        require(auctionId != null, "A bid revision requires its auction");
        require(originatingAttemptId != null, "A bid revision requires its originating attempt");
        require(revisionSequence != null && revisionSequence > 0, "A bid revision sequence must be positive");
        require(confirmedTotalAmount != null && confirmedTotalAmount.signum() > 0,
                "A confirmed bid amount must be positive");
        require(confirmedAt != null, "A bid revision requires its confirmation time");
        AuctionBidRevisionEntity revision = new AuctionBidRevisionEntity();
        revision.organizationId = organizationId;
        revision.bidId = bidId;
        revision.auctionId = auctionId;
        revision.originatingAttemptId = originatingAttemptId;
        revision.revisionSequence = revisionSequence;
        revision.confirmedTotalAmount = confirmedTotalAmount;
        revision.confirmedAt = confirmedAt;
        return revision;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}

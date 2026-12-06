package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * One entry of a student in an auction (US #11436 T01, DEC-038). Accounting
 * keeps one hold per order and account, so every entry has its own row, its
 * own hold and its own {@code order_id}: a student has one live row (not
 * withdrawn) and, when the auction lets a withdrawn bidder bid again, any
 * number of withdrawn ones before it. A row is never reused for a later entry.
 * Its {@code Long} identity is the {@code AUCTION_BID} aggregate of the hold
 * saga, so every hold command and answer of the bidder is correlated to it.
 * The one-live-row rule is the partial unique index of {@code V41}, which the
 * H2 schema Hibernate builds for the tests cannot express.
 */
@Entity
@Table(name = "auction_bids",
        indexes = {
                @Index(name = AuctionBidEntity.HOLD_ID_INDEX, columnList = "hold_id", unique = true),
                @Index(name = "uk_auction_bid_hold_order_student", columnList = "hold_order_id, student_id",
                        unique = true),
                @Index(name = "idx_auction_bid_auction_student", columnList = "auction_id, student_id")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionBidEntity {

    /**
     * Unique index behind the resolution of uncorrelated hold events by
     * {@code hold_id}: at most one bid holds a hold, so the lookup never
     * finds two rows.
     */
    public static final String HOLD_ID_INDEX = "idx_auction_bid_hold_id";

    /** Coin precision shared with the auction amounts. */
    public static final int AMOUNT_PRECISION = 19;

    /** Whole coins use the existing two-decimal money scale. */
    public static final int AMOUNT_SCALE = 2;

    /** Saga aggregate identity ({@code BIGSERIAL}). */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Organization of the bid: the one of its auction. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Auction the bid belongs to. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /**
     * Accounting {@code order_id} of the hold of this entry: the auction id on the
     * student's first entry, a random UUID on every later one, because Accounting
     * rejects a second hold with the same account and order whatever the first
     * one became. Every command about this bid's hold, and the winner's delivery,
     * use it.
     */
    @Column(name = "hold_order_id", nullable = false, updatable = false)
    private UUID holdOrderId;

    /** Course of the auction, copied for the outbox key without a join. */
    @Column(name = "course_id", nullable = false, updatable = false,
            length = CourseCatalogOfferEntity.COURSE_ID_LENGTH)
    private String courseId;

    /** Bidding student. */
    @Column(name = "student_id", nullable = false, updatable = false,
            length = OrderEntity.STUDENT_ID_LENGTH)
    private String studentId;

    /**
     * Total amount Accounting holds for the bid; it can only grow. An increase
     * in flight is never written here: it changes only on
     * {@code HOLD_INCREASED}, and the requested total is modelled by the
     * bidding task (#8412).
     */
    @Column(name = "amount", nullable = false, precision = AMOUNT_PRECISION, scale = AMOUNT_SCALE)
    private BigDecimal amount;

    /** Accounting hold identifier, known once the hold is granted. */
    @Setter
    @Column(name = "hold_id", length = OrderEntity.CORRELATION_ID_LENGTH)
    private String holdId;

    /** Expiry of the Accounting hold, in UTC. */
    @Setter
    @Column(name = "hold_expires_at")
    private LocalDateTime holdExpiresAt;

    /** Bid state; its transitions are defined by the bidding task (#8412). */
    @Setter
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = CourseCatalogOfferEntity.ENUM_LENGTH)
    private AuctionBidStatus status;

    /**
     * Moment the student withdrew the bid; {@code null} for every bid that was
     * not withdrawn. It is the marker a repeated withdrawal replays on.
     */
    @Column(name = "withdrawn_at")
    private LocalDateTime withdrawnAt;

    /** Optimistic concurrency token managed by JPA. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Insertion timestamp, immutable after persistence. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Creates the first bid of a student on an auction, waiting for its hold;
     * its hold uses the auction id as {@code order_id}.
     * @param auction persisted auction the bid belongs to
     * @param studentId bidding student
     * @param amount positive amount to hold
     * @return a new bid in {@link AuctionBidStatus#HOLD_REQUESTED}
     */
    public static AuctionBidEntity place(AuctionEntity auction, String studentId, BigDecimal amount) {
        return entry(auction, studentId, amount, auction == null ? null : auction.getId());
    }

    /**
     * Creates a later entry of a student who withdrew an earlier bid: a new row
     * whose hold uses a new random {@code order_id}, so Accounting accepts it
     * next to the hold of the withdrawn one.
     * @param auction persisted auction the bid belongs to
     * @param studentId bidding student
     * @param amount positive amount to hold
     * @return a new bid in {@link AuctionBidStatus#HOLD_REQUESTED}
     */
    public static AuctionBidEntity reenter(AuctionEntity auction, String studentId, BigDecimal amount) {
        return entry(auction, studentId, amount, UUID.randomUUID());
    }

    /**
     * Builds a new entry waiting for its hold, with the given order id.
     * @param auction persisted auction the bid belongs to
     * @param studentId bidding student
     * @param amount positive amount to hold
     * @param holdOrderId Accounting {@code order_id} of the entry's hold
     * @return the new bid
     */
    private static AuctionBidEntity entry(AuctionEntity auction, String studentId, BigDecimal amount,
                                          UUID holdOrderId) {
        if (auction == null || auction.getId() == null) {
            throw new IllegalArgumentException("A bid requires a persisted auction");
        }
        if (studentId == null || studentId.isBlank()) {
            throw new IllegalArgumentException("A bid requires its student");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("A bid amount must be positive");
        }
        AuctionBidEntity bid = new AuctionBidEntity();
        bid.organizationId = auction.getOrganizationId();
        bid.auctionId = auction.getId();
        bid.holdOrderId = holdOrderId;
        bid.courseId = auction.getCourseId();
        bid.studentId = studentId;
        bid.amount = amount;
        bid.status = AuctionBidStatus.HOLD_REQUESTED;
        return bid;
    }

    /**
     * Applies a confirmed hold increase to the bid total. Only the confirmed
     * total is stored: the requested one lives in the pending attempt.
     *
     * @param newTotal new confirmed total, strictly greater than the current one
     */
    public void applyIncrease(BigDecimal newTotal) {
        if (newTotal == null || newTotal.signum() <= 0) {
            throw new IllegalArgumentException("An increased bid total must be positive");
        }
        if (amount == null || newTotal.compareTo(amount) <= 0) {
            throw new IllegalArgumentException("An increased bid total must exceed the confirmed amount");
        }
        amount = newTotal;
    }

    /**
     * Withdraws a confirmed bid: the hold stays until Accounting answers the
     * release command, so the bid enters {@link AuctionBidStatus#WITHDRAWN}
     * and stops counting as a confirmed offer in the meantime (US-8395,
     * Task-8413). The instant is persisted so a repeat of the same withdrawal
     * is answered with the original moment instead of the current one.
     *
     * @param at application instant of the withdrawal
     */
    public void withdraw(LocalDateTime at) {
        if (status != AuctionBidStatus.ACTIVE && status != AuctionBidStatus.OUTBID) {
            throw new IllegalStateException(
                    "Only a confirmed auction bid can be withdrawn; status=" + status);
        }
        status = AuctionBidStatus.WITHDRAWN;
        this.withdrawnAt = at;
    }

    /** Initializes the audit timestamps. */
    @PrePersist
    protected void beforeInsert() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    /** Updates the audit timestamp. */
    @PreUpdate
    protected void beforeUpdate() {
        updatedAt = LocalDateTime.now();
    }
}

package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Idempotent request to create or increase an auction bid.
 * The bid link is nullable while Accounting confirmation is pending because a
 * first request exists before its confirmed bid aggregate does.
 */
@Entity
@Table(name = "auction_bid_attempts",
        uniqueConstraints = @UniqueConstraint(name = AuctionBidAttemptEntity.IDEMPOTENCY_CONSTRAINT,
                columnNames = {"auction_id", "student_id", "idempotency_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuctionBidAttemptEntity {

    /** Unique constraint for a student's idempotency key within one auction. */
    public static final String IDEMPOTENCY_CONSTRAINT = "uk_auction_bid_attempt_idempotency";

    /** Persistence identity. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Organization of the request: the one of its auction. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Auction receiving the request. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Student submitting the request. */
    @Column(name = "student_id", nullable = false, updatable = false, length = OrderEntity.STUDENT_ID_LENGTH)
    private String studentId;

    /** Confirmed bid created or increased by this request, once available. */
    @Column(name = "bid_id")
    private Long bidId;

    /** Requested new total rather than a delta. */
    @Column(name = "requested_total_amount", nullable = false, updatable = false,
            precision = AuctionBidEntity.AMOUNT_PRECISION, scale = AuctionBidEntity.AMOUNT_SCALE)
    private BigDecimal requestedTotalAmount;

    /** Client-supplied idempotency key. */
    @Column(name = "idempotency_key", nullable = false, updatable = false,
            length = OrderEntity.CORRELATION_ID_LENGTH)
    private String idempotencyKey;

    /** SHA-256 fingerprint of the normalized request body. */
    @Column(name = "request_fingerprint", nullable = false, updatable = false,
            length = OrderEntity.FINGERPRINT_LENGTH)
    private String requestFingerprint;

    /** Request processing state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = OrderEntity.ENUM_LENGTH)
    private AuctionBidAttemptStatus status;

    /** Optimistic concurrency token. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /** Creation timestamp. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Creates a pending request.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId requesting student
     * @param requestedTotalAmount positive requested total
     * @param idempotencyKey request idempotency key
     * @param requestFingerprint normalized request SHA-256 fingerprint
     * @return a new pending attempt
     */
    public static AuctionBidAttemptEntity pending(UUID organizationId, UUID auctionId, String studentId,
                                                   BigDecimal requestedTotalAmount, String idempotencyKey,
                                                   String requestFingerprint) {
        return pending(organizationId, auctionId, studentId, requestedTotalAmount, idempotencyKey, requestFingerprint, null);
    }

    /**
     * Creates a pending request with a caller-supplied creation timestamp.
     * @param organizationId organization of the auction
     * @param auctionId auction identifier
     * @param studentId requesting student
     * @param requestedTotalAmount positive requested total
     * @param idempotencyKey request idempotency key
     * @param requestFingerprint normalized request SHA-256 fingerprint
     * @param createdAt application-clock creation timestamp, or null for the
     *                  persistence fallback
     * @return a new pending attempt
     */
    public static AuctionBidAttemptEntity pending(UUID organizationId, UUID auctionId, String studentId,
                                                   BigDecimal requestedTotalAmount, String idempotencyKey,
                                                   String requestFingerprint, LocalDateTime createdAt) {
        require(organizationId != null, "A bid attempt requires its organization");
        require(auctionId != null, "A bid attempt requires its auction");
        require(studentId != null && !studentId.isBlank(), "A bid attempt requires its student");
        require(requestedTotalAmount != null && requestedTotalAmount.signum() > 0,
                "A bid attempt amount must be positive");
        require(idempotencyKey != null && !idempotencyKey.isBlank(), "A bid attempt requires an idempotency key");
        require(requestFingerprint != null && requestFingerprint.length() == OrderEntity.FINGERPRINT_LENGTH,
                "A bid attempt requires a SHA-256 request fingerprint");
        AuctionBidAttemptEntity attempt = new AuctionBidAttemptEntity();
        attempt.organizationId = organizationId;
        attempt.auctionId = auctionId;
        attempt.studentId = studentId;
        attempt.requestedTotalAmount = requestedTotalAmount;
        attempt.idempotencyKey = idempotencyKey;
        attempt.requestFingerprint = requestFingerprint;
        attempt.status = AuctionBidAttemptStatus.PENDING;
        attempt.createdAt = createdAt;
        return attempt;
    }

    /**
     * Links the request to the confirmed bid and completes it.
     * @param confirmedBidId persisted bid identifier
     */
    public void confirmWith(Long confirmedBidId) {
        require(confirmedBidId != null, "A confirmed attempt requires its bid");
        require(status == AuctionBidAttemptStatus.PENDING, "Only a pending bid attempt can be confirmed");
        bidId = confirmedBidId;
        status = AuctionBidAttemptStatus.CONFIRMED;
    }

    /** Marks a pending request rejected without linking or changing a bid. */
    public void reject() {
        require(status == AuctionBidAttemptStatus.PENDING, "Only a pending bid attempt can be rejected");
        status = AuctionBidAttemptStatus.REJECTED;
    }

    /** Initializes audit timestamps. */
    @PrePersist
    protected void beforeInsert() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    /** Updates the audit timestamp. */
    @PreUpdate
    protected void beforeUpdate() {
        updatedAt = LocalDateTime.now();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}

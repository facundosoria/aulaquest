package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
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
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing an AI credit order tracked against LLM service.
 * Tracks reservation, payment hold correlation, and asynchronous delivery.
 */
@Entity
@Table(name = "ai_credit_orders", indexes = {
        @Index(name = "idx_ai_credit_order_org_course", columnList = "organization_id, course_id"),
        @Index(name = "idx_ai_credit_order_delivery_retry", columnList = "delivery_status, next_attempt_at"),
        @Index(name = "idx_ai_credit_order_refund_retry", columnList = "refund_status, refund_requested_at")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_ai_credit_orders_refund_event_id", columnNames = "refund_event_id")
})
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiCreditOrderEntity {

    /**
     * Column length for identifier fields.
     */
    public static final int ID_LENGTH = 100;

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 40;

    /** Column length of an Accounting UUID kept as text. */
    public static final int EXTERNAL_ID_LENGTH = 36;

    /** Column length of a refund rejection reason and of LLM's terminal state. */
    public static final int REFUND_CODE_LENGTH = 64;

    /** Precision of a coin amount. */
    public static final int AMOUNT_PRECISION = 19;

    /** Scale of a coin amount. */
    public static final int AMOUNT_SCALE = 2;

    /**
     * Primary key.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Tenant organization identifier.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Course cohort identifier.
     */
    @Column(name = "course_id", nullable = false, length = ID_LENGTH)
    private String courseId;

    /**
     * Student identifier who receives the credits.
     */
    @Column(name = "student_id", nullable = false, length = ID_LENGTH)
    private String studentId;

    /**
     * Unique business identifier sent to LLM service
     * (order reference or auction UUID).
     */
    @Column(name = "llm_order_id", nullable = false, unique = true)
    private UUID llmOrderId;

    /**
     * Source of the credits purchase: ORDER or AUCTION.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = ENUM_LENGTH)
    private AiCreditSourceType sourceType;

    /**
     * Identifier of the source entity (order id or auction id).
     */
    @Column(name = "source_id", nullable = false, length = ID_LENGTH)
    private String sourceId;

    /**
     * Offer reference, a decimal id ({@code "42"}, b8-candidate-2).
     */
    @Column(name = "offer_ref", nullable = false, length = ID_LENGTH)
    private String offerRef;

    /**
     * LLM capacity pool identifier linked to this offer.
     */
    @Column(name = "capacity_pool_id")
    private UUID capacityPoolId;

    /**
     * Quantity of credits ordered. Must be positive and multiple of 10.
     */
    @Column(name = "credits_quantity", nullable = false)
    private Integer creditsQuantity;

    /**
     * Reservation identifier assigned by LLM service.
     */
    @Column(name = "reservation_id")
    private UUID reservationId;

    /**
     * Current reservation status in LLM service.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "reservation_status", nullable = false, length = ENUM_LENGTH)
    private AiCreditReservationStatus reservationStatus;

    /**
     * Asynchronous delivery status towards LLM service.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "delivery_status", nullable = false, length = ENUM_LENGTH)
    private AiCreditDeliveryStatus deliveryStatus;

    /**
     * Bank hold identifier confirmed before requesting delivery.
     */
    @Column(name = "hold_id", length = ID_LENGTH)
    private String holdId;

    /**
     * Last error code returned by LLM service or delivery job.
     */
    @Column(name = "last_error_code", length = ID_LENGTH)
    private String lastErrorCode;

    /**
     * Number of delivery retry attempts performed.
     */
    @Builder.Default
    @Column(name = "attempts", nullable = false)
    private Integer attempts = 0;

    /**
     * Timestamp for next scheduled delivery retry attempt.
     */
    @Column(name = "next_attempt_at")
    private LocalDateTime nextAttemptAt;

    /**
     * Accounting {@code order_id} of the charged hold: the order reference of
     * a purchase, the auction id of a first bid, or the random id of a
     * re-entry (tpi-market#373). Recorded when the delivery is scheduled.
     */
    @Column(name = "hold_order_id", length = EXTERNAL_ID_LENGTH)
    private String holdOrderId;

    /**
     * Coins Accounting debited for this order, compared by Accounting with
     * the debit when a refund is requested ({@code AMOUNT_MISMATCH}).
     */
    @Column(name = "charged_amount", precision = AMOUNT_PRECISION, scale = AMOUNT_SCALE)
    private BigDecimal chargedAmount;

    /**
     * First {@code delivery_blocked} answer of LLM; the blocked window is
     * counted from here and never restarts.
     */
    @Column(name = "delivery_blocked_since")
    private LocalDateTime deliveryBlockedSince;

    /** Refund state, {@code null} while the order is no refund candidate. */
    @Enumerated(EnumType.STRING)
    @Column(name = "refund_status", length = ENUM_LENGTH)
    private AiCreditRefundStatus refundStatus;

    /**
     * {@code event_id} of the last {@code PURCHASE_REFUND_REQUESTED}; the
     * answers carry it as {@code correlation_id}.
     */
    @Column(name = "refund_event_id")
    private UUID refundEventId;

    /** When the refund request was last written (first send or resend). */
    @Column(name = "refund_requested_at")
    private LocalDateTime refundRequestedAt;

    /** When Accounting's answer was applied. */
    @Column(name = "refund_resolved_at")
    private LocalDateTime refundResolvedAt;

    /** Reason of {@code PURCHASE_REFUND_REJECTED}. */
    @Column(name = "refund_rejection_reason", length = REFUND_CODE_LENGTH)
    private String refundRejectionReason;

    /** Accounting {@code COINS_REVERSAL} entry of the refund. */
    @Column(name = "refund_reversal_entry_id", length = EXTERNAL_ID_LENGTH)
    private String refundReversalEntryId;

    /** Accounting debit entry the refund reversed. */
    @Column(name = "refund_original_entry_id", length = EXTERNAL_ID_LENGTH)
    private String refundOriginalEntryId;

    /**
     * Terminal state LLM reported when it closed the order without delivery
     * (tpi-llm#434), sent as {@code llm_order_status}.
     */
    @Column(name = "llm_order_status", length = REFUND_CODE_LENGTH)
    private String llmOrderStatus;

    /** When LLM closed the order without delivery, as LLM reported it. */
    @Column(name = "llm_closed_at")
    private LocalDateTime llmClosedAt;

    /**
     * Record creation timestamp.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /**
     * Record last update timestamp.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Optimistic locking version.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Lifecycle callback before persist.
     */
    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
        if (this.attempts == null) {
            this.attempts = 0;
        }
        if (this.reservationStatus == null) {
            this.reservationStatus = AiCreditReservationStatus.PENDING;
        }
        if (this.deliveryStatus == null) {
            this.deliveryStatus = AiCreditDeliveryStatus.NOT_REQUESTED;
        }
    }

    /**
     * Tells whether a refund was requested or already happened, so the coins
     * must never be followed by credits: no delivery may run any more.
     *
     * @return {@code true} while the refund is requested or done
     */
    public boolean isRefundInProgressOrDone() {
        return refundStatus == AiCreditRefundStatus.REQUESTED || refundStatus == AiCreditRefundStatus.REFUNDED;
    }

    /**
     * Lifecycle callback before update.
     */
    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}

package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.exceptions.IllegalOrderStateTransitionException;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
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
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Entity representing a purchase order (`Orden`) that carries the student's
 * redemption of course coins for a catalog offer across the saga. The
 * `status` field is guarded by {@link #transitionTo(OrderStatus)}; its
 * Lombok setter is suppressed, so JPA hydration is the only other writer.
 * {@link #cancel(OrderCancellationReason)} is the only path that ever
 * reaches {@link OrderStatus#CANCELLED} (US-138 T05, D7/CD13): a bare
 * {@link #transitionTo(OrderStatus)} call targeting {@code CANCELLED}
 * throws {@link IllegalArgumentException}.
 */
@Entity
@Table(name = "orders",
       indexes = @Index(name = "idx_orders_org_student_course",
                        columnList = "organization_id, student_id, course_id"),
       uniqueConstraints = {
               @UniqueConstraint(name = OrderEntity.IDEMPOTENCY_KEY_CONSTRAINT,
                                      columnNames = {"organization_id", "student_id", "idempotency_key"}),
               @UniqueConstraint(name = OrderEntity.ORDER_REF_CONSTRAINT,
                                      columnNames = "order_ref")
       })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderEntity {

    /**
     * Column length for the course cohort identifier.
     */
    public static final int COURSE_ID_LENGTH = 100;

    /**
     * Column length for the student identifier.
     */
    public static final int STUDENT_ID_LENGTH = 100;

    /**
     * Column length for external correlation tokens (hold, reservation, idempotency).
     */
    public static final int CORRELATION_ID_LENGTH = 100;

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 30;

    /**
     * Decimal precision for the applied price snapshot.
     */
    public static final int PRICE_PRECISION = 12;

    /**
     * Decimal scale for the applied price snapshot.
     */
    public static final int PRICE_SCALE = 2;

    /**
     * Hex length of a SHA-256 request fingerprint.
     */
    public static final int FINGERPRINT_LENGTH = 64;

    /**
     * Name of the database composite unique constraint on the organization,
     * student and idempotency key.
     */
    public static final String IDEMPOTENCY_KEY_CONSTRAINT = "uk_orders_student_idempotency_key";

    /**
     * Partial unique index that keeps a student from holding a robot skin
     * twice in the organization (V61).
     */
    public static final String ROBOT_SKIN_PER_STUDENT_INDEX = "uk_orders_robot_skin_per_student";

    /**
     * Name of the database unique constraint on the order reference UUID.
     */
    public static final String ORDER_REF_CONSTRAINT = "uk_orders_order_ref";

    /**
     * Unique identifier for the order.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization that owns the order: the one of the offer purchased. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Canonical UUID reference assigned at order creation, used as
     * correlation ID across external integrations (e.g. Accounting
     * HOLD_CREATE_REQUESTED) while preserving internal primary key
     * {@link #id} and legacy compatibility. Immutable once persisted.
     */
    @Column(name = "order_ref", updatable = false)
    private UUID orderRef;

    /**
     * Course cohort identifier the purchased offer belongs to.
     */
    @Column(name = "course_id", nullable = false, length = COURSE_ID_LENGTH)
    private String courseId;

    /**
     * Identifier of the student redeeming the offer.
     */
    @Column(name = "student_id", nullable = false, length = STUDENT_ID_LENGTH)
    private String studentId;

    /**
     * Discriminator for the order kind: direct catalog purchase or chest draw
     * purchase (US-12004 T01 / Task #12016).
     */
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "order_kind", nullable = false, length = ENUM_LENGTH)
    private OrderKind orderKind = OrderKind.DIRECT;

    /**
     * Identifier of the purchased chest, set only when {@link #orderKind} is
     * {@link OrderKind#CHEST}.
     */
    @Column(name = "chest_id")
    private Long chestId;

    /**
     * Identifier of the purchased catalog offer, set only when
     * {@link #orderKind} is {@link OrderKind#DIRECT}.
     */
    @Column(name = "offer_id")
    private Long offerId;

    /**
     * Item type snapshot copied from the offer at order creation time, so
     * confirmation can skip reading the offer when it is not needed (issue
     * #81). Nullable: orders created before this column existed have no
     * snapshot and fall back to reading the offer.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "item_type", length = ENUM_LENGTH)
    private ItemType itemType;

    /**
     * Template of the robot skin this order buys, null for any other
     * item. The partial unique index
     * {@code uk_orders_robot_skin_per_student} keeps a student from
     * holding the same skin twice in the organization, even from two
     * courses at once.
     */
    @Column(name = "robot_skin_template_id", length = CourseCatalogOfferEntity.TEMPLATE_ID_LENGTH)
    private String robotSkinTemplateId;

    /**
     * Offer name snapshot copied at order creation time, so the purchase
     * notice keeps the name the student saw even if the professor edits the
     * offer later (US-1051 T02). Nullable: older orders have no snapshot.
     */
    @Column(name = "offer_name", length = CourseCatalogOfferEntity.NAME_LENGTH)
    private String offerName;

    /**
     * Units purchased, copied at order creation time (US-1051 T02): the
     * lives the offer grants for a life, and 1 otherwise. Nullable: older
     * orders have no snapshot.
     */
    @Column(name = "quantity")
    private Integer quantity;

    /**
     * Icon shape copied from the offer at order creation time (DEC-046), so
     * a later offer edit keeps what the student bought. Null for a chest
     * order.
     */
    @Column(name = "icon_shape")
    private Integer iconShape;

    /**
     * Icon colour variant copied from the offer with {@link #iconShape}.
     */
    @Column(name = "icon_variant", length = ItemIcon.VARIANT_LENGTH)
    private String iconVariant;

    /**
     * Price snapshot copied from the offer at order creation time (RF-CFG-06).
     */
    @Column(name = "applied_price", nullable = false, precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal appliedPrice;

    /**
     * Current saga state. Assigned only via {@link #transitionTo(OrderStatus)}
     * or JPA hydration.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private OrderStatus status;

    /**
     * Banco-issued hold identifier, set at {@code HOLD_REQUESTED}.
     */
    @Column(name = "hold_id", length = CORRELATION_ID_LENGTH)
    private String holdId;

    /**
     * Persisted cause of a {@code CANCELLED} status (US-138 T05, D7).
     * {@code null} for every non-cancelled order and for a legacy
     * {@code CANCELLED} row persisted before this column existed; consumers
     * MUST treat a {@code null} value as
     * {@link OrderCancellationReason#ITEM_PROVISION_FAILED}.
     * Assigned only inside {@link #cancel(OrderCancellationReason)}.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "cancellation_reason", length = ENUM_LENGTH)
    private OrderCancellationReason cancellationReason;

    /**
     * Persisted cause of a hold rejection (DEC-009, US-5193 T07).
     * {@code null} for orders that were not rejected during the hold phase.
     * Assigned inside {@link #reject(OrderRejectionReason)} or when
     * transitioning to {@link OrderStatus#REJECTED_INSUFFICIENT_FUNDS}.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "rejection_reason", length = ENUM_LENGTH)
    private OrderRejectionReason rejectionReason;

    /**
     * Settlement follow-up mark (US-6268 T04): {@code SETTLED_UNCREDITED}
     * when Accounting rejected the life credit of this already-charged
     * order. {@code null} otherwise. Assigned only inside
     * {@link #markSettledUncredited(LifeCreditRejectionReason)}.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "settlement_mark", length = ENUM_LENGTH)
    private OrderSettlementMark settlementMark;

    /** Administrative follow-up cause; null for unmarked historical rows. */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "review_reason", length = ENUM_LENGTH)
    private OrderReviewReason reviewReason;

    /**
     * Accounting reported that the remote item revocation failed (US-7697
     * T05). Independent of {@link #reviewReason}, which holds a single cause:
     * this flag is never lost when the order already carries another mark.
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "revoke_failed", nullable = false, columnDefinition = "boolean default false")
    private boolean revokeFailed;

    /**
     * Flags that the order reached {@code ITEM_PROVISIONED} and awaits
     * off-thread
     * cohort membership revalidation and confirmation (Task #14242).
     */
    @Setter(AccessLevel.NONE)
    @Column(name = "membership_check_pending", nullable = false, columnDefinition = "boolean default false")
    private boolean membershipCheckPending;

    /**
     * Accounting's reason for not crediting the lives (US-6268 T04), set
     * together with {@link #settlementMark}.
     */
    @Enumerated(EnumType.STRING)
    @Setter(AccessLevel.NONE)
    @Column(name = "uncredited_reason", length = ENUM_LENGTH)
    private LifeCreditRejectionReason uncreditedReason;

    /**
     * Expiry of the Banco hold, set together with {@link #holdId} when the hold
     * is granted. Null until granted, or when Banco omits the expiry. Holds the
     * UTC wall-clock time of Banco's {@code Instant}, not the server's zone.
     */
    @Column(name = "hold_expires_at")
    private LocalDateTime holdExpiresAt;

    /**
     * Time this service observed Banco granting the hold, stored in the same
     * application-zone wall-clock basis as {@code updatedAt}. A later
     * confirmation deadline must not infer the hold's lifetime from the
     * earlier order creation timestamp.
     */
    @Column(name = "hold_granted_at")
    private LocalDateTime holdGrantedAt;

    /**
     * Stock reservation identifier, set only for finite-stock offers.
     */
    @Column(name = "stock_reservation_id", length = CORRELATION_ID_LENGTH)
    private String stockReservationId;

    /**
     * Client-supplied idempotency key. Unique per student and organization at
     * the database level ({@code uk_orders_student_idempotency_key}); a
     * soft-deleted order still occupies its key (see
     * {@code OrderRepository#findByIdempotencyKeyAndStudentId}).
     */
    @Column(name = "idempotency_key", nullable = false, length = CORRELATION_ID_LENGTH)
    private String idempotencyKey;

    /**
     * SHA-256 (hex) of the canonical purchase content (studentId, courseId,
     * offerId). Distinguishes a legitimate retry (same fingerprint) from a
     * key conflict. Nullable at the DB level; the purchase flow sets it.
     */
    @Column(name = "request_fingerprint", length = FINGERPRINT_LENGTH)
    private String requestFingerprint;

    /**
     * Timestamp when the order was created.
     */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * Timestamp when the order was last updated.
     */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /**
     * Soft delete indicator for audit trail compliance (RF-NFR-01).
     */
    @Column(name = "deleted", nullable = false)
    private Boolean deleted;

    /**
     * Optimistic-locking version (change 4, proposal §2). Standard JPA
     * optimistic locking closing the lost-update risk between a concurrent
     * {@code requestProvision}/{@code expireGrantedHold} write and any other
     * short-transaction write path on this entity: a stale write now fails
     * fast with {@code ObjectOptimisticLockingFailureException} instead of
     * silently overwriting. {@code @ColumnDefault("0")} backfills existing
     * rows under {@code ddl-auto=update} so Hibernate never has to increment
     * a {@code null} version.
     */
    @Version
    @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Moves the order to the given state, enforcing the canonical transition table.
     *
     * @param target destination state
     * @throws IllegalOrderStateTransitionException when the transition is not allowed
     */
    public void transitionTo(OrderStatus target) {
        if (target == OrderStatus.CANCELLED) {
            throw new IllegalArgumentException("CANCELLED requires cancel(OrderCancellationReason)");
        }
        if (target == OrderStatus.REJECTED) {
            throw new IllegalArgumentException("REJECTED requires reject(OrderRejectionReason)");
        }
        applyTransition(target);
        if (target == OrderStatus.REJECTED_INSUFFICIENT_FUNDS && this.rejectionReason == null) {
            this.rejectionReason = OrderRejectionReason.INSUFFICIENT_FUNDS;
        }
    }

    /**
     * Rejects the order with the given reason (DEC-009, US-5193 T07).
     * Transitions the order to {@link OrderStatus#REJECTED_INSUFFICIENT_FUNDS}
     * when the reason is {@link OrderRejectionReason#INSUFFICIENT_FUNDS}, or
     * to {@link OrderStatus#REJECTED} for any other rejection reason.
     * Rejects a {@code null} reason without changing status or reason.
     *
     * @param reason the typed rejection reason, MUST NOT be {@code null}
     * @throws IllegalArgumentException when {@code reason} is {@code null}
     * @throws IllegalOrderStateTransitionException when the order's current
     *         status cannot transition to the target rejection status
     */
    public void reject(OrderRejectionReason reason) {
        if (reason == null) {
            throw new IllegalArgumentException("Rejection reason must not be null");
        }
        OrderStatus target = reason == OrderRejectionReason.INSUFFICIENT_FUNDS
                ? OrderStatus.REJECTED_INSUFFICIENT_FUNDS
                : OrderStatus.REJECTED;
        if (this.status == OrderStatus.CREATED && reason == OrderRejectionReason.AI_CREDITS_UNAVAILABLE) {
            this.status = target;
            this.updatedAt = LocalDateTime.now();
            this.rejectionReason = reason;
            return;
        }
        applyTransition(target);
        this.rejectionReason = reason;
    }

    /**
     * Cancels the order, the only way to reach {@link OrderStatus#CANCELLED}
     * (US-138 T05, D7/CD13). Rejects a {@code null} reason without changing
     * status or reason; a transition invalid for the order's current state
     * throws {@link IllegalOrderStateTransitionException} first, also
     * leaving the reason unset. Only when the transition itself succeeds is
     * {@link #cancellationReason} set, atomically with the transition.
     *
     * @param reason the cause of the cancellation, MUST NOT be {@code null}
     * @throws IllegalArgumentException when {@code reason} is {@code null}
     * @throws IllegalOrderStateTransitionException when the order's current
     *         status cannot transition to {@code CANCELLED}
     */
    public void cancel(OrderCancellationReason reason) {
        if (reason == null) {
            throw new IllegalArgumentException("Cancellation reason must not be null");
        }
        applyTransition(OrderStatus.CANCELLED);
        this.cancellationReason = reason;
    }

    /**
     * Marks a confirmed order as charged but not credited (US-6268 T04):
     * Accounting answered its {@code LIFE_PURCHASE_CONFIRMED} with
     * {@code LIFE_PURCHASE_REJECTED}. The status stays {@code CONFIRMED},
     * since the debit did happen; only the mark and the reason are set.
     *
     * @param reason Accounting's reason, MUST NOT be {@code null}
     * @throws IllegalArgumentException when {@code reason} is {@code null}
     * @throws IllegalStateException when the order is not
     *         {@code CONFIRMED}, or is already marked
     */
    public void markSettledUncredited(LifeCreditRejectionReason reason) {
        if (reason == null) {
            throw new IllegalArgumentException("Uncredited reason must not be null");
        }
        if (this.status != OrderStatus.CONFIRMED || this.settlementMark != null) {
            throw new IllegalStateException(String.format(
                    "Only an unmarked CONFIRMED order can be marked SETTLED_UNCREDITED: status=%s, mark=%s",
                    this.status, this.settlementMark));
        }
        this.settlementMark = OrderSettlementMark.SETTLED_UNCREDITED;
        this.uncreditedReason = reason;
        this.updatedAt = LocalDateTime.now();
    }

    /**
     * Marks an order for review once without changing its purchase state.
     *
     * @param reason administrative follow-up cause
     * @return true only when a new mark was written
     */
    public boolean markForReview(OrderReviewReason reason) {
        if (reason == null) {
            throw new IllegalArgumentException("Review reason must not be null");
        }
        if (reviewReason != null) {
            return false;
        }
        reviewReason = reason;
        return true;
    }

    /**
     * Flags that the remote item revocation failed, regardless of any review
     * reason already on the order (US-7697 T05).
     *
     * @return true only when the flag was newly set
     */
    public boolean markRevokeFailed() {
        if (revokeFailed) {
            return false;
        }
        revokeFailed = true;
        return true;
    }

    /**
     * Marks that this order is waiting for off-thread membership revalidation
     * before being confirmed or rolled back (Task #14242).
     */
    public void markMembershipCheckPending() {
        this.membershipCheckPending = true;
    }

    /**
     * Tells whether the order was charged but its lives were not credited.
     *
     * @return {@code true} when marked {@code SETTLED_UNCREDITED}
     */
    public boolean isSettledUncredited() {
        return settlementMark == OrderSettlementMark.SETTLED_UNCREDITED;
    }

    /**
     * Returns the order identifier string representation expected by Banco.
     * Prefers the canonical {@link #orderRef} UUID string, falling back to the
     * numeric {@link #id} for legacy rows lacking an {@code orderRef}.
     *
     * @return external order identifier string for Banco integrations
     */
    public String bankOrderId() {
        return orderRef != null ? orderRef.toString() : String.valueOf(id);
    }

    /**
     * Tells whether this is a chest order whose prize is delivered only after
     * the charge and is not an item: coins (DEC-034) or XP (DEC-033). A chest
     * order always stores the item type of the drawn item, so a chest order
     * without one drew coins or XP: nothing was delivered before the charge
     * and it has no offer to read, so the saga treats it as a life. Which of
     * the two it drew is in its stored draw.
     *
     * @return {@code true} for a chest order without an item type
     */
    public boolean isChestPostChargePrize() {
        return orderKind == OrderKind.CHEST && itemType == null;
    }

    /**
     * Shared transition write, enforcing the canonical transition table with
     * no restriction on the target status. {@link #transitionTo(OrderStatus)}
     * and {@link #cancel(OrderCancellationReason)} are the only callers.
     *
     * @param target destination state
     * @throws IllegalOrderStateTransitionException when the transition is not allowed
     */
    private void applyTransition(OrderStatus target) {
        if (this.status == null || !this.status.canTransitionTo(target)) {
            throw new IllegalOrderStateTransitionException(this.status, target);
        }
        this.status = target;
        this.updatedAt = LocalDateTime.now();
    }

    /**
     * Lifecycle callback before insertion: sets safe defaults and
     * normalizes the price.
     *
     * <p>{@code now} is truncated to microsecond precision because the
     * {@code TIMESTAMP} column this value is persisted to only preserves
     * microseconds: an untruncated {@link LocalDateTime#now()} (which on
     * some JVM/OS clock sources carries sub-microsecond digits) would
     * silently lose precision on the next read, making a value built from
     * the in-memory entity (e.g. the response to the request that created
     * this order) differ from a value rebuilt after a database round trip
     * (e.g. an idempotency replay's response) — bit-identical responses
     * require the in-memory and the persisted value to already match.</p>
     */
    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        if (this.updatedAt == null) {
            this.updatedAt = now;
        }
        if (this.deleted == null) {
            this.deleted = Boolean.FALSE;
        }
        if (this.orderKind == null) {
            this.orderKind = OrderKind.DIRECT;
        }
        if (this.orderRef == null) {
            this.orderRef = UUID.randomUUID();
        }
        normalizeAppliedPriceScale();
    }

    /**
     * Lifecycle callback before update: bumps the audit timestamp and
     * re-normalizes the price.
     */
    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        normalizeAppliedPriceScale();
    }

    /**
     * Normalizes {@code appliedPrice} to {@link #PRICE_SCALE} when present.
     */
    private void normalizeAppliedPriceScale() {
        this.appliedPrice = normalizePrice(this.appliedPrice);
    }

    /**
     * Normalizes a price snapshot to {@link #PRICE_SCALE} with HALF_UP
     * rounding. Single normalization rule (item 10 / FD7), shared by the
     * service's price snapshot and this entity's lifecycle hooks so the
     * scale is applied in exactly one place.
     *
     * @param price the price to normalize, may be {@code null}
     * @return the normalized price, or {@code null} when {@code price} is
     *     {@code null}
     */
    public static BigDecimal normalizePrice(BigDecimal price) {
        return price == null ? null : price.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }
}

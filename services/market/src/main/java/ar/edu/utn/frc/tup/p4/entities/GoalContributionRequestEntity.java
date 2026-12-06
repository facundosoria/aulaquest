package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.UUID;
import java.time.temporal.ChronoUnit;

/**
 * Entity recording an idempotent goal contribution request
 * ({@code goal_contribution_request}, US-9464 CA3, sections 3.2 and 8.1,
 * Taiga task #9486).
 *
 * <p>Because a student may contribute multiple times to the same collective
 * goal in {@code FREE} mode (or retry after a rejected initial hold),
 * idempotency keys cannot live as a single column on
 * {@link GoalContributionEntity}. Each accepted contribution request stores
 * its {@code (student_id, idempotency_key)} pair, the SHA-256
 * {@link #requestFingerprint} produced by {@code RequestFingerprintService},
 * and the snapshot of result fields ({@link #contributionId},
 * {@link #requestedAmount}, {@link #effectiveAmount}) needed to replay
 * the {@code 202} response bit-identically on legitimate retries.</p>
 */
@Entity
@Table(name = "goal_contribution_request",
       uniqueConstraints = {
               @UniqueConstraint(
                       name = GoalContributionRequestEntity.IDEMPOTENCY_KEY_CONSTRAINT,
                       columnNames = {"organization_id", "student_id", "idempotency_key"})
       })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoalContributionRequestEntity {

    /**
     * Column length for the student identifier, matching {@link OrderEntity}.
     */
    public static final int STUDENT_ID_LENGTH = 100;

    /**
     * Column length for the client-supplied idempotency key, matching
     * {@link OrderEntity#CORRELATION_ID_LENGTH}.
     */
    public static final int CORRELATION_ID_LENGTH = 100;

    /**
     * Hex length of a SHA-256 request fingerprint, matching
     * {@link OrderEntity#FINGERPRINT_LENGTH}.
     */
    public static final int FINGERPRINT_LENGTH = 64;

    /**
     * Name of the composite unique constraint on
     * {@code (organization_id, student_id, idempotency_key)} (CA3).
     */
    public static final String IDEMPOTENCY_KEY_CONSTRAINT =
            "uk_goal_contribution_request_student_idempotency_key";

    /**
     * Decimal precision for contribution coin amounts, mirroring
     * {@link OrderEntity#PRICE_PRECISION}.
     */
    public static final int PRICE_PRECISION = OrderEntity.PRICE_PRECISION;

    /**
     * Decimal scale for contribution coin amounts, mirroring
     * {@link OrderEntity#PRICE_SCALE}.
     */
    public static final int PRICE_SCALE = OrderEntity.PRICE_SCALE;

    /**
     * Unique primary key for the idempotency request record.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the request: the one of its goal. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Identifier of the target collective goal ({@code goal.id}).
     */
    @Column(name = "goal_id", nullable = false)
    private Long goalId;

    /**
     * Identifier of the contributing student.
     */
    @Column(name = "student_id", nullable = false, length = STUDENT_ID_LENGTH)
    private String studentId;

    /**
     * Client-supplied idempotency key, unique per student via
     * {@link #IDEMPOTENCY_KEY_CONSTRAINT} (CA3).
     */
    @Column(name = "idempotency_key",
            nullable = false,
            length = CORRELATION_ID_LENGTH)
    private String idempotencyKey;

    /**
     * SHA-256 (hex) fingerprint of the canonical contribution request content,
     * produced by {@code RequestFingerprintService}. Distinguishes a legitimate
     * retry from an idempotency key conflict.
     */
    @Column(name = "request_fingerprint",
            nullable = false,
            length = FINGERPRINT_LENGTH)
    private String requestFingerprint;

    /**
     * Identifier of the {@link GoalContributionEntity} row created or updated
     * by this request, stored to replay the {@code 202} response.
     */
    @Column(name = "contribution_id", nullable = false)
    private Long contributionId;

    /**
     * Raw coin amount requested by the student before backend clipping
     * (optional / nullable when not supplied in FIXED mode, {@code >= 0} when
     * present).
     */
    @Column(name = "requested_amount",
            precision = PRICE_PRECISION,
            scale = PRICE_SCALE)
    private BigDecimal requestedAmount;

    /**
     * Effective coin amount accepted after backend clipping (section 3.2, D13;
     * {@code > 0}), returned in the {@code 202} response and replayed on
     * idempotent retries.
     */
    @Column(name = "effective_amount",
            nullable = false,
            precision = PRICE_PRECISION,
            scale = PRICE_SCALE)
    private BigDecimal effectiveAmount;

    /**
     * Timestamp when the idempotency record was created.
     */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    /**
     * Sets {@link #effectiveAmount}, rejecting null or non-positive values
     * because only accepted positive contributions are recorded (US-9464 §3.2).
     *
     * @param effective effective accepted coin amount, must be {@code > 0}
     * @throws IllegalArgumentException when {@code effective} is null or
     *         negative
     */
    public void setEffectiveAmount(BigDecimal effective) {
        BigDecimal normalized = normalizeAmount(effective);
        if (normalized == null || normalized.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "effectiveAmount must be non-null and > 0");
        }
        this.effectiveAmount = normalized;
    }

    /**
     * Sets {@link #requestedAmount}, rejecting negative values when present
     * (CA5).
     *
     * @param requested requested coin amount, or {@code null}
     * @throws IllegalArgumentException when {@code requested} is negative
     */
    public void setRequestedAmount(BigDecimal requested) {
        if (requested != null && requested.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "requestedAmount must not be negative");
        }
        this.requestedAmount = normalizeAmount(requested);
    }

    /**
     * Validates that {@link #effectiveAmount} is non-null and {@code > 0}, and
     * that {@link #requestedAmount} is {@code >= 0} when present (CA5).
     *
     * @throws IllegalArgumentException when any amount invariant is violated
     */
    public void validateAmountInvariants() {
        BigDecimal normalizedEffective = normalizeAmount(this.effectiveAmount);
        if (normalizedEffective == null
                || normalizedEffective.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(
                    "effectiveAmount must be non-null and > 0");
        }
        if (this.requestedAmount != null
                && this.requestedAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "requestedAmount must not be negative");
        }
    }

    /**
     * Normalizes a coin amount to {@link #PRICE_SCALE} with HALF_UP rounding.
     *
     * @param amount the amount to normalize, may be {@code null}
     * @return normalized amount, or {@code null} when {@code amount} is null
     */
    public static BigDecimal normalizeAmount(BigDecimal amount) {
        return amount == null ? null
                : amount.setScale(PRICE_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * Lifecycle callback before insertion: initializes {@link #createdAt}
     * (truncated to microsecond precision for bit-identical replay) when
     * unset, then normalizes scales and validates amount invariants. The
     * required effective amount is always validated, including when both
     * amount fields were omitted.
     */
    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now().truncatedTo(ChronoUnit.MICROS);
        }
        normalizeAmountScales();
        validateAmountInvariants();
    }

    /**
     * Normalizes present amount fields to {@link #PRICE_SCALE}.
     */
    private void normalizeAmountScales() {
        this.effectiveAmount = normalizeAmount(this.effectiveAmount);
        this.requestedAmount = normalizeAmount(this.requestedAmount);
    }
}

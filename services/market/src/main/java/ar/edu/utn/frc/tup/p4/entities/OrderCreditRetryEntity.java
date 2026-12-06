package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.ColumnDefault;

/**
 * Resends of the credit command of one order after Accounting answered
 * {@code TECHNICAL_FAILURE} (tpi-market#427). One row per order, created by
 * the first such answer and kept afterwards as a record of the resends.
 *
 * <p>{@code nextResendAt} is set while a resend is due and cleared once it is
 * written or no longer applies; {@code resends} counts the resends written.
 * When an answer arrives after as many resends as the policy allows, the
 * order gets its final outcome instead of another resend.</p>
 */
@Entity
@Table(name = "order_credit_retries")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderCreditRetryEntity {

    /** Column length of the kind. */
    private static final int KIND_LENGTH = 10;

    /** Order whose credit command is resent. */
    @Id
    @Column(name = "order_id", nullable = false)
    private Long orderId;

    /** Organization of the order. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Credit command resent. */
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = KIND_LENGTH)
    private CreditRetryKind kind;

    /** Resends already written. */
    @Column(name = "resends", nullable = false)
    private int resends;

    /** When the next resend is due, or {@code null} when none is pending. */
    @Column(name = "next_resend_at")
    private LocalDateTime nextResendAt;

    /** First {@code TECHNICAL_FAILURE} answer for the order. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Last change. */
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    /** Optimistic lock, so the job and an answer never both win. */
    @Version
    @ColumnDefault("0")
    @Column(name = "version", nullable = false)
    private Long version;

    /**
     * Starts the resends of an order, with no resend scheduled yet.
     *
     * @param order the order whose credit command failed
     * @param kind credit command to resend
     * @param now current moment
     * @return the new record
     */
    public static OrderCreditRetryEntity start(OrderEntity order, CreditRetryKind kind, LocalDateTime now) {
        if (order.getId() == null || order.getOrganizationId() == null || kind == null) {
            throw new IllegalArgumentException("A credit retry requires a persisted order, its organization and a kind");
        }
        OrderCreditRetryEntity retry = new OrderCreditRetryEntity();
        retry.orderId = order.getId();
        retry.organizationId = order.getOrganizationId();
        retry.kind = kind;
        retry.createdAt = now;
        retry.updatedAt = now;
        return retry;
    }

    /**
     * Schedules the next resend after a {@code TECHNICAL_FAILURE} answer. A
     * resend already pending is kept as it is, so a repeated answer does not
     * push it back.
     *
     * @param delays waits before each resend, from the policy
     * @param now current moment
     * @return {@code true} when a resend is pending, {@code false} when the
     *     policy allows no more resends
     */
    public boolean scheduleNext(List<Duration> delays, LocalDateTime now) {
        if (nextResendAt != null) {
            return true;
        }
        if (resends >= delays.size()) {
            return false;
        }
        nextResendAt = now.plus(delays.get(resends));
        updatedAt = now;
        return true;
    }

    /**
     * Tells whether a resend is due.
     *
     * @param now current moment
     * @return {@code true} when a resend is pending and its time has come
     */
    public boolean isDue(LocalDateTime now) {
        return nextResendAt != null && !nextResendAt.isAfter(now);
    }

    /**
     * Records a written resend; the next one waits for Accounting's answer.
     *
     * @param now current moment
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void markResent(LocalDateTime now) {
        resends++;
        nextResendAt = null;
        updatedAt = now;
    }

    /**
     * Drops the pending resend because it no longer applies.
     *
     * @param now current moment
     */
    @SuppressWarnings("PMD.NullAssignment")
    public void close(LocalDateTime now) {
        nextResendAt = null;
        updatedAt = now;
    }
}

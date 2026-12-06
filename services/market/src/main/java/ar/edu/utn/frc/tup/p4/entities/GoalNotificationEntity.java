package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Entity representing an asynchronous notification intent row for a collective
 * goal (US-9479 T02 / Task-9560).
 *
 * <p>Inserted in the same database transaction as the goal state change
 * without calling external dependencies. Later dispatched asynchronously by
 * {@code GoalNotificationDispatchJob} into the transactional outbox after
 * resolving recipients.</p>
 */
@Entity
@Table(name = "goal_notification",
       indexes = {
               @Index(name = GoalNotificationEntity.STATUS_ID_INDEX,
                      columnList = "status, id")
       })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoalNotificationEntity {

    /**
     * Name of the composite index on (status, id).
     */
    public static final String STATUS_ID_INDEX = "idx_goal_notification_status_id";

    /**
     * Column length for enum string representations.
     */
    public static final int ENUM_LENGTH = 30;

    /**
     * Column length for event type strings.
     */
    public static final int EVENT_TYPE_LENGTH = 60;

    /**
     * Decimal precision for goal coin amounts, mirroring
     * {@link GoalEntity#PRICE_PRECISION}.
     */
    public static final int PRICE_PRECISION = GoalEntity.PRICE_PRECISION;

    /**
     * Decimal scale for goal coin amounts, mirroring {@link GoalEntity#PRICE_SCALE}.
     */
    public static final int PRICE_SCALE = GoalEntity.PRICE_SCALE;

    /**
     * Primary key identifier.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * Organization of the notification: the one of its goal. Immutable.
     */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /**
     * Identifier of the collective goal this notification refers to.
     */
    @Column(name = "goal_id", nullable = false)
    private Long goalId;

    /**
     * Domain event type to produce.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = EVENT_TYPE_LENGTH)
    private GoalNotificationType eventType;

    /**
     * Snapshot of the goal's confirmed coin amount at the time of the event.
     */
    @Column(name = "confirmed_amount", nullable = false, precision = PRICE_PRECISION, scale = PRICE_SCALE)
    private BigDecimal confirmedAmount;

    /**
     * Snapshot of the goal's closing deadline at the time of the event.
     */
    @Column(name = "closes_at", nullable = false)
    private LocalDateTime closesAt;

    /**
     * Optional coin outcome, present only for FAILED and CANCELLED notifications.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "coins_outcome", length = ENUM_LENGTH)
    private GoalCoinsOutcome coinsOutcome;

    /**
     * Optional cancellation reason, present only for CANCELLED notifications.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancel_reason", length = ENUM_LENGTH)
    private GoalCancelReason cancelReason;

    /**
     * Processing status of this notification intent row.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private GoalNotificationStatus status;

    /**
     * Number of failed dispatch attempts so far.
     */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /**
     * Message or details of the last failed attempt, if any.
     */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "last_error")
    private String lastError;

    /**
     * Instant this notification intent was recorded.
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Instant this notification was successfully dispatched to the outbox.
     */
    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    /**
     * Optimistic locking version ensuring single dispatch across concurrent instances.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}

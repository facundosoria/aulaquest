package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Transactional-outbox row (US-138 T07, N1). Written in the exact same
 * database transaction as the state change that produces it (KD4: {@code id}
 * normally equals the envelope's {@code eventId}; settlement timeout replays
 * use a fresh transport row id carrying the unchanged canonical envelope),
 * and later delivered by
 * {@code OutboxRelayService} or, under the {@code mock} transport, by
 * {@code LoopbackDispatcher} (KD2). Closes T05's CD7 gap: no publish is ever
 * silently swallowed.
 */
@Entity
@Table(name = "outbox_events")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OutboxEventEntity {

    /**
     * Column length for the aggregate type discriminator.
     */
    public static final int AGGREGATE_TYPE_LENGTH = 30;

    /**
     * Aggregate type of the rows produced by the purchase saga (KD5).
     */
    public static final String AGGREGATE_ORDER = "ORDER";

    /**
     * Aggregate type of the rows produced by a catalog offer (US-1052 T02).
     */
    public static final String AGGREGATE_OFFER = "OFFER";

    /**
     * Aggregate type of the commands of one goal contribution, one hold per
     * student, keyed by the student id (US-9472 T03).
     */
    public static final String AGGREGATE_GOAL_CONTRIBUTION = "GOAL_CONTRIBUTION";

    /**
     * Aggregate type of the commands of a whole collective goal (US-9472
     * T03). Not written yet: the story that adds those commands also builds
     * their agreed key, {@code course_id:order_id}.
     */
    public static final String AGGREGATE_GOAL = "GOAL";

    /**
     * Aggregate type of the hold commands of one auction bid, one hold per
     * bidder, keyed by the bidder's account {@code student_id:course_id}
     * (US-11436 T02, DEC-038). The id is the bid's, never the auction's.
     */
    public static final String AGGREGATE_AUCTION_BID = "AUCTION_BID";

    /**
     * Aggregate type of the parameter catalog snapshot (tpi-market#273): the
     * aggregate is Mercado itself, so the row is keyed {@code T09_MARKET}
     * and its id is always {@code 0}.
     */
    public static final String AGGREGATE_PARAMETER_CATALOG = "PARAMETER_CATALOG";

    /**
     * Aggregate type of the refund command of one AI credit order
     * ({@code PURCHASE_REFUND_REQUESTED}, tpi-market#375), keyed by the
     * student's account {@code student_id:course_id}. The id is the
     * {@code ai_credit_orders} row's.
     */
    public static final String AGGREGATE_AI_CREDIT_ORDER = "AI_CREDIT_ORDER";

    /**
     * Aggregate type of the data-less {@code RESOURCE_CHANGED} signal
     * (tpi-market#445), keyed by course id. The id is the triggering
     * bid's, chest's or goal's.
     */
    public static final String AGGREGATE_RESOURCE_CHANGED = "RESOURCE_CHANGED";

    /**
     * Column length for the message key; matches the course id length,
     * the key of the offer notices (US-1052 T02).
     */
    public static final int MESSAGE_KEY_LENGTH = 100;

    /**
     * Column length for the destination topic name.
     */
    public static final int TOPIC_LENGTH = 100;

    /**
     * Column length for the domain event/command type.
     */
    public static final int EVENT_TYPE_LENGTH = 60;

    /**
     * Primary key, assigned by the writer as the envelope's {@code eventId}
     * (KD4), never database-generated.
     */
    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    /**
     * Organization of the aggregate row that produced this event, read from
     * that row when the event is written (order, offer, goal, contribution or
     * auction bid). Immutable. Absent only on the parameter catalog row, which
     * belongs to no organization (the database allows it for that aggregate only).
     */
    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    /**
     * Discriminator of the aggregate that produced this row:
     * {@link #AGGREGATE_ORDER} (KD5), {@link #AGGREGATE_OFFER} (US-1052 T02),
     * {@link #AGGREGATE_GOAL_CONTRIBUTION} or {@link #AGGREGATE_GOAL}
     * (US-9472 T03), {@link #AGGREGATE_AUCTION_BID} (US-11436 T02), or
     * {@link #AGGREGATE_PARAMETER_CATALOG} (tpi-market#273),
     * {@link #AGGREGATE_AI_CREDIT_ORDER} (tpi-market#375),
     * {@link #AGGREGATE_RESOURCE_CHANGED} (tpi-market#445).
     */
    @Column(name = "aggregate_type", nullable = false, length = AGGREGATE_TYPE_LENGTH)
    private String aggregateType;

    /**
     * Identifier of the aggregate that produced this row: the order id
     * (KD5, KD10: correlation resolves back to this column), the offer id,
     * the goal or contribution id, or the auction bid id.
     */
    @Column(name = "aggregate_id", nullable = false)
    private Long aggregateId;

    /**
     * Kafka message key chosen by the writer (US-1052 T02: the course id of
     * an offer notice; US-9472 T03: the student id of a goal contribution;
     * US-11436 T02: {@code student_id:course_id} of an auction bid).
     * Nullable: order rows may leave it empty, and the relay resolves their
     * key from the order's {@code studentId} (KD5).
     */
    @Column(name = "message_key", length = MESSAGE_KEY_LENGTH)
    private String messageKey;

    /**
     * Destination topic this row must be delivered to.
     */
    @Column(name = "topic", nullable = false, length = TOPIC_LENGTH)
    private String topic;

    /**
     * Domain command/event type carried by {@link #payload} (KD10: also
     * disambiguates a shared correlation, e.g. which {@code HOLD_REJECTED}
     * command this row answers).
     */
    @Column(name = "event_type", nullable = false, length = EVENT_TYPE_LENGTH)
    private String eventType;

    /**
     * Serialized JSON body of the full {@code EventEnvelope} (KD3: a plain
     * string end to end, no type headers). Mapped as unbounded text, not a
     * {@code @Lob}: on Postgres a {@code @Lob} becomes an {@code oid} large
     * object that cannot be read in auto-commit mode, which is how the relay
     * reads its batch (issue #190).
     */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "payload", nullable = false)
    private String payload;

    /**
     * Instant this row was written, used by the relay's delivery order
     * (KD6: {@code ORDER BY created_at ASC, id ASC}).
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /**
     * Delivery flag: {@code false} until the relay (or the mock loopback)
     * successfully delivers this row, per the transactional-outbox spec.
     */
    @Column(name = "processed", nullable = false)
    private boolean processed;

    /**
     * Instant this row was successfully relayed or delivered
     * (US-9477 T03 / Task-9553). Null while {@link #processed} is false.
     */
    @Column(name = "processed_at")
    private Instant processedAt;

    /**
     * Number of failed delivery attempts so far (US-5219 T06). Incremented by
     * the relay on every failed send; never reset. The column default lets
     * {@code ddl-auto=update} add it to a table that already has rows.
     */
    @Column(name = "attempts", nullable = false, columnDefinition = "integer default 0")
    private int attempts;

    /**
     * Earliest instant the relay may retry this row (US-5219 T06): set after
     * a failed send to now plus the growing backoff. {@code null} when the row
     * has not failed yet, or when it has run out of attempts.
     */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    /**
     * Failure state (US-5219 T06): {@code true} once the row used up the
     * configured maximum of attempts. The relay never selects such a row
     * again; it stays in the table for manual follow-up. The column default
     * lets {@code ddl-auto=update} add it to a table that already has rows.
     */
    @Column(name = "failed", nullable = false, columnDefinition = "boolean default false")
    private boolean failed;
}

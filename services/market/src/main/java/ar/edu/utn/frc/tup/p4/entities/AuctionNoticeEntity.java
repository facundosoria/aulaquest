package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionNoticeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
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
 * One auction notice to Notificaciones (US-8395 / Task-11471), recorded in
 * the same transaction as the business change it announces.
 *
 * <p>The row is the ledger that keeps a business fact from being announced
 * twice: {@code dedupe_key} names the fact and is unique, and
 * {@code event_id} is derived from it, so a replayed answer, a sweep that
 * runs again or a restart can never write a second notice. Notices whose
 * recipients are known locally are written with their outbox row and start
 * as {@code DISPATCHED}; an opening waits as {@code PENDING} until the
 * dispatcher resolves the students of the course, like
 * {@link GoalNotificationEntity}.</p>
 */
@Entity
@Table(name = "auction_notices",
       uniqueConstraints = {
               @UniqueConstraint(name = AuctionNoticeEntity.DEDUPE_KEY_UNIQUE, columnNames = "dedupe_key"),
               @UniqueConstraint(name = AuctionNoticeEntity.EVENT_ID_UNIQUE, columnNames = "event_id")
       },
       indexes = {
               @Index(name = AuctionNoticeEntity.STATUS_ID_INDEX, columnList = "status, id"),
               @Index(name = AuctionNoticeEntity.AUCTION_TYPE_INDEX, columnList = "auction_id, event_type")
       })
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuctionNoticeEntity {

    /** Name of the unique constraint on {@code dedupe_key}. */
    public static final String DEDUPE_KEY_UNIQUE = "uk_auction_notices_dedupe_key";

    /** Name of the unique constraint on {@code event_id}. */
    public static final String EVENT_ID_UNIQUE = "uk_auction_notices_event_id";

    /** Name of the index the dispatcher reads pending rows by. */
    public static final String STATUS_ID_INDEX = "idx_auction_notices_status_id";

    /** Name of the index the terminal-state sweep reads by. */
    public static final String AUCTION_TYPE_INDEX = "idx_auction_notices_auction_type";

    /** Column length of the business fact key. */
    public static final int DEDUPE_KEY_LENGTH = 200;

    /** Column length of the enum columns. */
    public static final int ENUM_LENGTH = 30;

    /** Primary key; also the outbox {@code aggregate_id} of the notice. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Envelope {@code event_id}, derived from {@link #dedupeKey}. */
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Business fact the notice announces, unique. */
    @Column(name = "dedupe_key", nullable = false, updatable = false, length = DEDUPE_KEY_LENGTH)
    private String dedupeKey;

    /** Organization of the auction; the notice is announced inside it. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Auction the notice is about. */
    @Column(name = "auction_id", nullable = false, updatable = false)
    private UUID auctionId;

    /** Course of the auction; the Kafka key of {@code market.events}. */
    @Column(name = "course_id", nullable = false, updatable = false,
            length = CourseCatalogOfferEntity.COURSE_ID_LENGTH)
    private String courseId;

    /** Notice type, also the envelope {@code event_type}. */
    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = ENUM_LENGTH)
    private AuctionNoticeType eventType;

    /** Processing state. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = ENUM_LENGTH)
    private AuctionNoticeStatus status;

    /** Failed dispatch attempts so far. */
    @Column(name = "attempts", nullable = false)
    private int attempts;

    /** Message of the last failed attempt, if any. */
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR)
    @Column(name = "last_error")
    private String lastError;

    /** When the notice was recorded. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** When its outbox row was written. */
    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    /** Optimistic lock, so two dispatchers never write the same notice. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}

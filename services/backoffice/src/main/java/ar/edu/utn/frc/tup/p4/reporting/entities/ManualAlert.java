package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Alert a teacher or ADMIN writes for students of one course, with no
 * threshold behind it (#11865, HU23). It is created and notified in one
 * transaction, so {@code createdAt} is also when the notices were queued.
 */
@Entity
@Table(name = "manual_alert", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
public class ManualAlert {

    /** Maximum character length of the idempotency key. */
    public static final int IDEMPOTENCY_KEY_MAX_LENGTH = 200;

    /** Maximum character length of the course and user identifiers. */
    public static final int IDENTIFIER_LENGTH = 64;

    /** Maximum character length of the title. */
    public static final int TITLE_MAX_LENGTH = 120;

    /** Maximum character length of the message, the same limit as a manual notice. */
    public static final int MESSAGE_MAX_LENGTH = 450;

    /**
     * Most students one request can choose. Well above a course, it bounds
     * the notices and outbox rows a single transaction writes.
     */
    public static final int MAX_SELECTED_STUDENTS = 500;

    /** Character length of the request hash: a SHA-256 in lowercase hex. */
    public static final int REQUEST_HASH_LENGTH = 64;

    /** Character length of the recipients column. */
    private static final int RECIPIENTS_LENGTH = 16;

    /** Identifier of the alert. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Client key that makes the creation idempotent; unique per author. */
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = IDEMPOTENCY_KEY_MAX_LENGTH)
    private String idempotencyKey;

    /** Organization that owns the alert, taken from the resolved scope. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Course whose students receive the alert. */
    @Column(name = "course_id", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String courseId;

    /** Names the alert in the Backoffice list; students receive only the message. */
    @Column(name = "title", nullable = false, updatable = false, length = TITLE_MAX_LENGTH)
    private String title;

    /** Text each student receives as the body of the notice. */
    @Column(name = "message", nullable = false, updatable = false, length = MESSAGE_MAX_LENGTH)
    private String message;

    /** Whether the whole course or chosen students receive it. */
    @Enumerated(EnumType.STRING)
    @Column(name = "recipients", nullable = false, updatable = false, length = RECIPIENTS_LENGTH)
    private ManualAlertRecipients recipients;

    /** Number of student notices queued in the outbox. */
    @Column(name = "notices_count", nullable = false, updatable = false)
    private int noticesCount;

    /** User who created the alert (X-User-Id). */
    @Column(name = "created_by", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String createdBy;

    /** Instant the alert was created and its notices queued. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Fingerprint of the request: tells a replay from a reused key. */
    @Column(name = "request_hash", nullable = false, updatable = false, length = REQUEST_HASH_LENGTH)
    private String requestHash;

    /**
     * When an ADMIN took the alert out of the lists; null while it is listed.
     * The notices already sent are never retracted.
     */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;
}

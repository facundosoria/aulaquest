package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Notice sent by a teacher or ADMIN to a cohort student (S3-31).
 *
 * <p>The idempotency key avoids duplicate dispatches inside an organization.</p>
 */
@Entity
@Table(name = "notice_dispatch", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
public class NoticeDispatch {

    /** Maximum character length of the idempotency key. */
    public static final int IDEMPOTENCY_KEY_MAX_LENGTH = 200;

    /** Maximum character length of the course ID and user identifier. */
    public static final int IDENTIFIER_LENGTH = 64;

    /** Maximum character length of the notice reason. */
    public static final int REASON_MAX_LENGTH = 450;

    /** Column character length allocated in PostgreSQL for reason. */
    public static final int REASON_COLUMN_LENGTH = 500;

    /** Identifier of the notice. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Organization of the course; the idempotency key is unique inside it. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Client key that makes the notice idempotent. */
    @Column(name = "idempotency_key", nullable = false,
            updatable = false, length = IDEMPOTENCY_KEY_MAX_LENGTH)
    private String idempotencyKey;

    /** Course the student belongs to. */
    @Column(name = "course_id", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String courseId;

    /** Student who receives the notice. */
    @Column(name = "student_id", nullable = false, updatable = false)
    private UUID studentId;

    /** Free-text reason typed by the teacher; at most 450 characters. */
    @Column(name = "reason", nullable = false, updatable = false, length = REASON_COLUMN_LENGTH)
    private String reason;

    /** User who requested the notice (X-User-Id). */
    @Column(name = "requested_by", nullable = false, updatable = false, length = IDENTIFIER_LENGTH)
    private String requestedBy;

    /** Instant the notice was accepted. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}

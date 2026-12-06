package ar.edu.utn.frc.tup.p4.assessment.retest.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code challenge_retest_batches} (V132).
 *
 * <p>The application reads and writes the table through {@code RetestRepository} with JDBC, so this
 * entity has no repository. It exists so that Hibernate creates the table on H2 (dev and the in-memory
 * tests, where Flyway is off) and so that {@code ddl-auto=validate} accepts it on PostgreSQL. The checks,
 * the foreign key and the indexes live only in V132.
 */
@Entity
@Table(name = "challenge_retest_batches")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class RetestBatchEntity {

    /** Length of the challenge identifier, as V132 declares it. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Length of the tests commit, as V132 declares it. */
    private static final int TESTS_SHA_LENGTH = 64;

    /** Length of a professor identifier, as V132 declares it. */
    private static final int USER_LENGTH = 64;

    /** Length of the rubric mode, as V132 declares it. */
    private static final int RUBRIC_MODE_LENGTH = 8;

    /** Length of the AI policy, as V132 declares it. */
    private static final int POLICY_LENGTH = 16;

    /** Length of the idempotency key and of the request hash, as V132 declares them. */
    private static final int KEY_LENGTH = 64;

    /** Stable identifier of the batch. */
    @Id
    @Column(name = "batch_id", nullable = false, updatable = false)
    private UUID batchId;

    /** Organization that owns the batch, taken from the persisted challenge. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The challenge whose tests changed. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** The tests commit every attempt of the batch is run against. */
    @Column(name = "tests_sha", nullable = false, updatable = false, length = TESTS_SHA_LENGTH)
    private String testsSha;

    /** Why the professor asked for the retest. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    /** The professor who asked. */
    @Column(name = "requested_by", nullable = false, updatable = false, length = USER_LENGTH)
    private String requestedBy;

    /** When the batch was asked. */
    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    /** Key that makes a repeated request answer with this same batch. */
    @Column(name = "idempotency_key", nullable = false, updatable = false, length = KEY_LENGTH)
    private String idempotencyKey;

    /** Hash of the request, to tell a repeat from the same key with another body. */
    @Column(name = "request_hash", nullable = false, updatable = false, length = KEY_LENGTH)
    private String requestHash;

    /** What happens to the scores the AI evaluator already gave: kept, or given again when the evidence changed. */
    @Column(name = "llm_policy", nullable = false, updatable = false, length = POLICY_LENGTH)
    private String llmPolicy;

    /** Which rubric the attempts are graded with: the one pinned to each attempt, or the current one. */
    @Column(name = "rubric_mode", nullable = false, updatable = false, length = RUBRIC_MODE_LENGTH)
    private String rubricMode;

    /** The professor who confirmed the grades, or null while the batch is open. */
    @Column(name = "confirmed_by", length = USER_LENGTH)
    private String confirmedBy;

    /** When the grades were confirmed, or null while the batch is open. */
    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    /** When the professor was told that the batch finished, or null while that was not announced (V224). */
    @Column(name = "finished_notified_at")
    private Instant finishedNotifiedAt;
}

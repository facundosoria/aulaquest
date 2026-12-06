package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Schema mapping of {@code attempt_similarity_jobs} (V137).
 *
 * <p>The table is read and written with JDBC by {@link SimilarityRepository}, so this entity has no
 * repository. It exists so that Hibernate creates the table on H2 (dev and the in-memory tests, where
 * Flyway is off) and so that {@code ddl-auto=validate} accepts it on PostgreSQL. The foreign key, the
 * check and the indexes live only in V137.
 */
@Entity
@Table(name = "attempt_similarity_jobs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class AttemptSimilarityJobEntity {

    /** Length of an algorithm version, as V195 declares it. */
    private static final int VERSION_LENGTH = 32;

    /** Length of an attempt or variant identifier, as V137 declares it. */
    private static final int ID_LENGTH = 36;

    /** Length of the challenge identifier, as V137 declares it. */
    private static final int CHALLENGE_LENGTH = 255;

    /** Length of the status, as V137 declares it. */
    private static final int STATUS_LENGTH = 16;

    /** Length of the error code, as V137 declares it. */
    private static final int ERROR_LENGTH = 64;

    /** The frozen attempt the job belongs to. */
    @Id
    @Column(name = "attempt_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String attemptId;

    /** Organization of the attempt, copied from its persisted row. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** The challenge the student saw. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = CHALLENGE_LENGTH)
    private String challengeId;

    /** The variant row the attempt was drawn to. */
    @Column(name = "variant_id", nullable = false, updatable = false, length = ID_LENGTH)
    private String variantId;

    /** PENDING, CLAIMED, DONE, SKIPPED or FAILED. */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status;

    /** How many times a worker took the job. */
    @Column(name = "tries", nullable = false)
    private int tries;

    /** When the job was registered. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Earliest moment of the next try. */
    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    /** When a worker took the job, or null. */
    @Column(name = "claimed_at")
    private Instant claimedAt;

    /** When the job ended, or null. */
    @Column(name = "completed_at")
    private Instant completedAt;

    /** Closed code of the last failure, or null. */
    @Column(name = "last_error", length = ERROR_LENGTH)
    private String lastError;

    /** Algorithm the job last ran with, or null when it never finished with a recorded one (V195). */
    @Column(name = "algorithm_version", length = VERSION_LENGTH)
    private String algorithmVersion;
}

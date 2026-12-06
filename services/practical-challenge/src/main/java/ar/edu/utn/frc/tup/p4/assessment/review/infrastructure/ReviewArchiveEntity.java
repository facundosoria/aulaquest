package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;


import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * The verified ZIP the desktop reviewer mode downloads for one review session.
 *
 * <p>It lives in its own table so a session read for authoring never loads the bytes. The code that
 * issues the archive computes its SHA-256 and size once; the desktop verifies both before it
 * extracts anything.</p>
 */
@Entity
@Table(name = "assessment_review_archives")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class ReviewArchiveEntity {

    /** Length of a hex encoded SHA-256. */
    private static final int HASH_LENGTH = 64;

    /** Length of an attempt identifier. */
    private static final int ATTEMPT_ID_LENGTH = 36;

    /** Length of a full commit SHA. */
    private static final int COMMIT_LENGTH = 40;

    /** Review session the archive belongs to. */
    @Id
    @Column(name = "review_id", nullable = false, updatable = false)
    private UUID reviewId;

    /** Entries of the frozen submission, as a ZIP. */
    @JdbcTypeCode(SqlTypes.LONGVARBINARY)
    @Column(name = "archive", nullable = false, updatable = false)
    private byte[] archive;

    /** SHA-256 of {@link #archive}, hex encoded. */
    @Column(name = "sha256", nullable = false, updatable = false, length = HASH_LENGTH)
    private String sha256;

    /** Number of bytes of {@link #archive}. */
    @Column(name = "byte_length", nullable = false, updatable = false)
    private long byteLength;

    /** Moment the archive was built. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Attempt the archive was built for; null on rows stored before the reuse was introduced. */
    @Column(name = "attempt_id", updatable = false, length = ATTEMPT_ID_LENGTH)
    private String attemptId;

    /** Frozen commit the archive was built from; null on rows stored before the reuse. */
    @Column(name = "submitted_sha", updatable = false, length = COMMIT_LENGTH)
    private String submittedSha;

    /** Version of the archive policy that produced the ZIP, so a policy change rebuilds it. */
    @Column(name = "policy_version", nullable = false, updatable = false)
    private int policyVersion;

    /**
     * Builds the archive row of a review session.
     * @param reviewId the review session
     * @param bytes the ZIP
     * @param hash SHA-256 of the ZIP
     * @param at moment it was built
     * @param attemptId the attempt the archive belongs to
     * @param submittedSha the frozen commit the archive was built from
     * @param policyVersion version of the archive policy that produced the ZIP
     * @return the row
     */
    public static ReviewArchiveEntity of(UUID reviewId, byte[] bytes, String hash, Instant at,
            String attemptId, String submittedSha, int policyVersion) {
        return ReviewArchiveEntity.builder()
                .reviewId(reviewId)
                .archive(bytes)
                .sha256(hash)
                .byteLength(bytes.length)
                .createdAt(at)
                .attemptId(attemptId)
                .submittedSha(submittedSha)
                .policyVersion(policyVersion)
                .build();
    }
}

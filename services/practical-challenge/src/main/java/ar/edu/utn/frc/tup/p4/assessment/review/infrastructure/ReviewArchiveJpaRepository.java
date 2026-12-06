package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores the verified ZIP of a review session and lets a later code reuse the one of the same
 * frozen submission.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ReviewArchiveJpaRepository extends JpaRepository<ReviewArchiveEntity, UUID> {

    /**
     * Finds the newest archive of a frozen submission under the same policy, so a second review code
     * does not read Git again.
     * @param attemptId the attempt
     * @param submittedSha the frozen commit
     * @param policyVersion version of the archive policy
     * @return the archive, when one was already built
     */
    Optional<ReviewArchiveEntity> findFirstByAttemptIdAndSubmittedShaAndPolicyVersionOrderByCreatedAtDesc(
            String attemptId, String submittedSha, int policyVersion);

    /**
     * Deletes the archives built before a moment, for the retention sweep.
     * @param cutoff moments before this are removed
     * @return number of deleted rows
     */
    @Modifying
    @Query("delete from ReviewArchiveEntity a where a.createdAt < :cutoff")
    int deleteByCreatedAtBefore(@Param("cutoff") Instant cutoff);

    /**
     * Extends the retention of a reused archive without loading its bytes.
     * @param reviewId session that owns the ZIP
     * @param now new creation moment
     * @return number of updated rows
     */
    @Modifying
    @Query("update ReviewArchiveEntity a set a.createdAt = :now where a.reviewId = :reviewId")
    int touchCreatedAt(@Param("reviewId") UUID reviewId, @Param("now") Instant now);
}

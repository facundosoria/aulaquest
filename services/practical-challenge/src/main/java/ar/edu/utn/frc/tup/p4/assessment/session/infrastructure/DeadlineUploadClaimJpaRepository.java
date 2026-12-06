package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/** Deadline upload claims, keyed by attempt. */
@SuppressWarnings("PMD.CommentSize")
public interface DeadlineUploadClaimJpaRepository extends JpaRepository<DeadlineUploadClaimEntity, String> {

    /**
     * Inserts a claim, never merging into an existing row: a second claim of the attempt fails on its primary key,
     * so the caller reads the winner instead of overwriting it.
     * @param claim the claim to insert
     * @return 1
     * @throws org.springframework.dao.DataIntegrityViolationException when the attempt already holds a claim
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query(value = "insert into deadline_upload_claims (attempt_id, session_id, commit_sha, upload_id, claimed_at, "
            + "upload_until, fallback_sha) values (:#{#claim.attemptId}, :#{#claim.sessionId}, "
            + ":#{#claim.commitSha}, :#{#claim.uploadId}, :#{#claim.claimedAt}, :#{#claim.uploadUntil}, "
            + ":#{#claim.fallbackSha})", nativeQuery = true)
    int insert(@Param("claim") DeadlineUploadClaimEntity claim);

    /**
     * Records, once, that the sealed commit of a claim was accepted. A confirmed claim is never touched again.
     * @param attemptId the attempt
     * @param sessionId the session bound to the claim
     * @param uploadId the claim
     * @param at the instant of the confirmation
     * @return 1 when this call confirmed it, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query(value = "update deadline_upload_claims set confirmed_at = :at where attempt_id = :attemptId "
            + "and session_id = :sessionId and upload_id = :uploadId and confirmed_at is null", nativeQuery = true)
    int confirm(@Param("attemptId") String attemptId, @Param("sessionId") UUID sessionId,
            @Param("uploadId") UUID uploadId, @Param("at") Instant at);
}

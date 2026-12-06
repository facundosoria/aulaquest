package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewTokenInvalidException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence and lifecycle of review codes, review tokens and their archives.
 *
 * <p>A code is stored as an HMAC and is live while it has no exchange and was not replaced. An
 * exchange locks the row and writes the token digest once, so two desktops cannot use the same
 * code. The token is a random value with 256 bits of entropy; only its SHA-256 is stored.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewSessionStore {

    /** Sessions and their codes. */
    private final ReviewSessionJpaRepository sessions;

    /** Verified archives. */
    private final ReviewArchiveJpaRepository archives;

    /** Sessions that reference an archive instead of copying its bytes. */
    private final ReviewArchiveRefJpaRepository archiveRefs;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the store.
     * @param sessionRepository sessions and codes
     * @param archiveRepository verified archives
     * @param archiveReferenceRepository references to a stored archive
     * @param timeSource time source
     */
    public ReviewSessionStore(ReviewSessionJpaRepository sessionRepository,
            ReviewArchiveJpaRepository archiveRepository,
            ReviewArchiveRefJpaRepository archiveReferenceRepository, Clock timeSource) {
        this.sessions = sessionRepository;
        this.archives = archiveRepository;
        this.archiveRefs = archiveReferenceRepository;
        this.clock = timeSource;
    }

    /**
     * Issues a code for an attempt, replacing the live one it had.
     * @param attemptId the attempt
     * @param teacherId the teacher who asked
     * @param codeHash the HMAC of the normalized code
     * @param expiresAt moment the code stops working
     * @return the stored session
     */
    @Transactional
    public ReviewSessionEntity issue(String attemptId, String teacherId, String codeHash, Instant expiresAt) {
        Instant now = clock.instant();
        sessions.findLiveByAttemptId(attemptId).ifPresent(previous -> {
            previous.invalidate(now);
            sessions.save(previous);
            sessions.flush();
        });
        return sessions.saveAndFlush(ReviewSessionEntity.builder()
                .attemptId(attemptId)
                .teacherId(teacherId)
                .codeHash(codeHash)
                .createdAt(now)
                .codeExpiresAt(expiresAt)
                .liveAttemptId(attemptId)
                .build());
    }

    /**
     * Reads the live session of a code without consuming it, so the package can be built first.
     * @param codeHash the HMAC of the normalized code
     * @return the session, when the code is unknown, used, replaced or expired
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSessionEntity> findLiveByCodeHash(String codeHash) {
        return sessions.findByCodeHash(codeHash).filter(row -> isLive(row, clock.instant()));
    }

    /**
     * Consumes a live code and stores the digest of the token it hands out with the verified archive
     * in one transaction: either the teacher gets the package or the code stays live.
     * @param codeHash the HMAC of the normalized code
     * @param tokenHash the SHA-256 of the token
     * @param tokenExpiresAt moment the token stops working
     * @param archive the verified ZIP with the submission it belongs to
     * @return the session that was opened
     * @throws ReviewCodeInvalidException when the code is unknown, used, replaced or expired
     */
    @Transactional
    public ReviewSessionEntity consumeWithArchive(String codeHash, String tokenHash, Instant tokenExpiresAt,
            ArchiveRow archive) {
        Instant now = clock.instant();
        ReviewSessionEntity session = sessions.findByCodeHashForUpdate(codeHash)
                .filter(row -> isLive(row, now))
                .orElseThrow(ReviewCodeInvalidException::new);
        session.consume(now, tokenHash, tokenExpiresAt);
        sessions.saveAndFlush(session);
        // A reused ZIP is referenced, never copied: the bytes stay in the row of the code that
        // built them. The update also moves the source retention forward, so a token that is still
        // valid never loses its ZIP on the day the old one turns 14 days old. If the source was
        // swept between the read and this transaction, keep the bytes in a new row.
        if (archive.sourceReviewId() != null
                && archives.touchCreatedAt(archive.sourceReviewId(), now) > 0) {
            archiveRefs.save(ReviewArchiveRefEntity.of(session.getId(), archive.sourceReviewId()));
        } else {
            archives.save(ReviewArchiveEntity.of(session.getId(), archive.bytes(), archive.sha256(), now,
                    archive.attemptId(), archive.submittedSha(), archive.policyVersion()));
        }
        return session;
    }

    /**
     * Verified ZIP of a frozen submission and the keys that let a later code reuse it.
     *
     * @param attemptId the attempt
     * @param submittedSha the frozen commit
     * @param policyVersion version of the archive policy that produced the ZIP
     * @param bytes the ZIP
     * @param sha256 SHA-256 of the ZIP
     * @param sourceReviewId session that owns the stored ZIP, or null when this row built it
     */
    public record ArchiveRow(String attemptId, String submittedSha, int policyVersion, byte[] bytes, String sha256,
            UUID sourceReviewId) {

        /**
         * Builds a row that stores its own ZIP.
         * @param attempt the attempt
         * @param sha the frozen commit
         * @param version archive policy version
         * @param zip the ZIP
         * @param zipSha256 SHA-256 of the ZIP
         */
        public ArchiveRow(String attempt, String sha, int version, byte[] zip, String zipSha256) {
            this(attempt, sha, version, zip, zipSha256, null);
        }
    }

    /**
     * Tells whether a code can still be exchanged, without exchanging it.
     * @param codeHash the HMAC of the normalized code
     * @return true when an exchange would succeed now
     */
    @Transactional(readOnly = true)
    public boolean isCodeLive(String codeHash) {
        Instant now = clock.instant();
        return sessions.findByCodeHash(codeHash).filter(row -> isLive(row, now)).isPresent();
    }

    // A code is live while nobody exchanged it, it was not replaced and it did not expire.
    private static boolean isLive(ReviewSessionEntity session, Instant now) {
        return session.getConsumedAt() == null
                && session.getInvalidatedAt() == null
                && session.getCodeExpiresAt().isAfter(now);
    }

    /**
     * Finds the session that owns a review token.
     * @param tokenHash the SHA-256 of the token
     * @return the session, when the token exists
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSessionEntity> findByTokenHash(String tokenHash) {
        return sessions.findByTokenHash(tokenHash);
    }

    /**
     * Finds the newest live token of an attempt and a teacher.
     * @param attemptId the attempt
     * @param teacherId the teacher
     * @param now moment used to discard expired tokens
     * @return the session, when one is still alive
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSessionEntity> findActiveToken(String attemptId, String teacherId, Instant now) {
        return sessions.findFirstByAttemptIdAndTeacherIdAndTokenHashIsNotNullAndTokenExpiresAtAfterOrderByTokenExpiresAtDesc(
                attemptId, teacherId, now);
    }

    /**
     * Moves the token expiry of a session forward.
     * @param session the session
     * @param expiresAt new expiry
     */
    @Transactional
    public void extendToken(ReviewSessionEntity session, Instant expiresAt) {
        session.extendToken(expiresAt);
        sessions.save(session);
    }

    /**
     * Deletes the token digest of a session and expires it.
     * @param session the session
     * @param at moment of the revocation
     */
    @Transactional
    public void revokeToken(ReviewSessionEntity session, Instant at) {
        session.revoke(at);
        sessions.save(session);
    }

    /**
     * Reads a session by its identifier.
     * @param reviewId the review session
     * @return the session
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSessionEntity> findById(UUID reviewId) {
        return sessions.findById(reviewId);
    }

    /**
     * Reads the verified archive of a review session.
     * @param reviewId the review session
     * @return the archive, when it was built
     */
    @Transactional(readOnly = true)
    public Optional<ReviewArchiveEntity> archiveOf(UUID reviewId) {
        return archives.findById(reviewId).or(() -> archiveRefs.findById(reviewId)
                .flatMap(reference -> archives.findById(reference.getSourceReviewId())));
    }

    /**
     * Requires a token that has not expired.
     * @param session the session found by its token digest
     * @return the session
     * @throws ReviewTokenInvalidException when the token is no longer valid
     */
    public ReviewSessionEntity requireLiveToken(ReviewSessionEntity session) {
        Instant expiresAt = session.getTokenExpiresAt();
        if (expiresAt == null || !expiresAt.isAfter(clock.instant())) {
            throw new ReviewTokenInvalidException();
        }
        return session;
    }
}

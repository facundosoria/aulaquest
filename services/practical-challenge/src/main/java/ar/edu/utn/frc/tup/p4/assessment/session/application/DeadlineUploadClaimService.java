package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeliveryHeadReader.DeliveryHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadWindowPolicy.Window;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException.Reason;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadClaimEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadClaimJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The authority of the automatic Desktop submission at the academic deadline of a Git {@code PRACTICE} attempt
 * with the {@code SUBMIT} time-limit policy. The server decides the time, the attempt and the session.
 *
 * <p>A claim reserves the single commit the current paired desktop sealed at the deadline. Before it is stored the
 * delivery head is read from the provider and kept as the fallback, so a sealed commit that never arrives cannot
 * later make the freeze pick changes nobody reserved. The claim is immutable and there is one per attempt: the same
 * session and commit get the same claim back, anything else is refused. Only its confirmation is written later,
 * once. No provider call or insert runs while the attempt row is locked; the state, the current session and the
 * time are checked again right before the insert.
 *
 * <p>The claim itself grants no Git write and freezes nothing: the Git layer asks {@link #findAuthorizedUpload}
 * and {@link #canIssueGitProof}, and the deadline freeze reads {@link #claimOf}.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.GodClass"})
public class DeadlineUploadClaimService {

    /** A Git object id, sha-1 or sha-256, in lowercase hexadecimal. */
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}|[0-9a-f]{64}");

    /** The all-zeroes id Git uses for a ref that does not exist: never a commit. */
    private static final Pattern ZERO_SHA = Pattern.compile("0+");

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Sessions. */
    private final SessionStore sessions;

    /** Stored claims. */
    private final DeadlineUploadClaimJpaRepository claims;

    /** Reads the fallback head from the provider. */
    private final DeliveryHeadReader heads;

    /** Feature switch and window. */
    private final DeadlineUploadWindowPolicy windows;

    /** The authoritative time. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param attemptRepository attempts of the students
     * @param sessionStore sessions
     * @param claimRepository stored claims
     * @param headReader reads the fallback head from the provider
     * @param windowPolicy feature switch and window
     * @param timeSource the authoritative time
     */
    DeadlineUploadClaimService(AttemptJpaRepository attemptRepository, SessionStore sessionStore,
            DeadlineUploadClaimJpaRepository claimRepository, DeliveryHeadReader headReader,
            DeadlineUploadWindowPolicy windowPolicy, Clock timeSource) {
        this.attempts = attemptRepository;
        this.sessions = sessionStore;
        this.claims = claimRepository;
        this.heads = headReader;
        this.windows = windowPolicy;
        this.clock = timeSource;
    }

    /**
     * Tells until when the session may upload its sealed commit after the deadline.
     * @param attempt the attempt
     * @param session the session reading its status
     * @return the end of the upload window, empty when the attempt or session does not qualify
     */
    public Optional<Instant> uploadUntilOf(AttemptEntity attempt, AssessmentSessionEntity session) {
        return uploadWindowOf(attempt, session).map(Window::endsAt);
    }

    /**
     * Reports the negotiated window alongside a persisted receipt as well as before it exists. This lets a
     * restarted Desktop recognize the receipt without restoring any authority to upload.
     * @param attempt the attempt
     * @param session the session reading its status
     * @return the negotiated end of the window, empty when not applicable
     */
    public Optional<Instant> lifecycleUploadUntilOf(AttemptEntity attempt, AssessmentSessionEntity session) {
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS && attempt.getSubmissionDatetime() == null) {
            return Optional.empty();
        }
        return negotiatedWindowOf(attempt, session).map(Window::endsAt);
    }

    private Optional<Window> negotiatedWindowOf(AttemptEntity attempt, AssessmentSessionEntity session) {
        return windows.enabled() && session.isSupportsDeadlineUpload() && eligible(attempt)
                ? windows.windowOf(attempt) : Optional.empty();
    }

    private Optional<Window> uploadWindowOf(AttemptEntity attempt, AssessmentSessionEntity session) {
        return attempt.getStatus() == AttemptStatus.IN_PROGRESS ? negotiatedWindowOf(attempt, session)
                : Optional.empty();
    }

    /**
     * Tells until when the attempt waits for a deadline upload of its latest paired session.
     * @param attempt the attempt
     * @return the end of the upload window, empty when the attempt or its latest session does not qualify
     */
    public Optional<Instant> uploadUntilOf(AttemptEntity attempt) {
        return latestUploadWindowOf(attempt).map(Window::endsAt);
    }

    private Optional<Window> latestUploadWindowOf(AttemptEntity attempt) {
        if (!windows.enabled() || attempt.getStatus() != AttemptStatus.IN_PROGRESS || !eligible(attempt)) {
            return Optional.empty();
        }
        return sessions.latestOf(attempt.getId()).filter(AssessmentSessionEntity::isSupportsDeadlineUpload)
                .flatMap(latest -> windows.windowOf(attempt));
    }

    /**
     * Tells whether a manual submit must be refused because the attempt waits for, or already had, its deadline
     * upload: after the deadline only the deadline freeze decides what is delivered, even once the window ended.
     * @param attempt the attempt, still in progress
     * @return true from the deadline on, for an attempt whose latest session opted in
     */
    public boolean blocksManualSubmit(AttemptEntity attempt) {
        return claims.existsById(attempt.getId())
                || latestUploadWindowOf(attempt).filter(window -> window.started(clock.instant())).isPresent();
    }

    /**
     * Tells whether a manual submit of an attempt in progress must be refused, see
     * {@link #blocksManualSubmit(AttemptEntity)}.
     * @param attemptId the attempt
     * @return true when the deadline freeze owns its delivery
     */
    public boolean blocksManualSubmit(String attemptId) {
        return attempts.findById(attemptId).filter(found -> found.getStatus() == AttemptStatus.IN_PROGRESS)
                .filter(this::blocksManualSubmit).isPresent();
    }

    /**
     * Tells, with the authoritative clock read now, whether a claim is still inside its upload window. A sealed
     * commit seen on the provider only counts as delivered while this holds.
     * @param claim the claim
     * @return true before the end of its window
     */
    public boolean isInsideWindow(DeadlineUploadClaimEntity claim) {
        return clock.instant().isBefore(claim.getUploadUntil());
    }

    /**
     * Reads the claim of an attempt, for the deadline freeze.
     * @param attemptId the attempt
     * @return the claim, when one was stored
     */
    public Optional<DeadlineUploadClaimEntity> claimOf(String attemptId) {
        return claims.findById(attemptId);
    }

    /**
     * Reserves the sealed commit of the session, or gives back the claim it already holds.
     * @param attemptId the attempt
     * @param sessionId the session whose device sealed the commit
     * @param commitSha the sealed commit
     * @return the claim
     * @throws DeadlineUploadRefusedException when nothing may be reserved
     */
    public DeadlineUploadClaim claim(String attemptId, UUID sessionId, String commitSha) {
        if (commitSha == null || !SHA.matcher(commitSha).matches() || ZERO_SHA.matcher(commitSha).matches()) {
            throw new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE);
        }
        requireClaimable(attemptId, sessionId);
        Optional<DeadlineUploadClaimEntity> existing = claims.findById(attemptId);
        if (existing.isPresent()) {
            return sameOrRefused(existing.get(), sessionId, commitSha);
        }
        if (heads.isBase(attemptId, commitSha)) {
            // The pristine starter commit is not a solution.
            throw new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE);
        }
        String fallback;
        try {
            fallback = heads.read(attemptId).orElse(null);
        } catch (DeliveryHeadUnavailableException unreadable) {
            throw new DeadlineUploadRefusedException(Reason.HEAD_UNAVAILABLE, unreadable);
        }
        Instant until = requireClaimable(attemptId, sessionId);
        DeadlineUploadClaimEntity candidate = DeadlineUploadClaimEntity.builder()
                .attemptId(attemptId).sessionId(sessionId).commitSha(commitSha)
                .uploadId(UUID.randomUUID()).claimedAt(clock.instant()).uploadUntil(until)
                .fallbackSha(fallback).build();
        try {
            claims.insert(candidate);
            return DeadlineUploadClaim.of(candidate);
        } catch (DataIntegrityViolationException lostRace) {
            DeadlineUploadClaimEntity winner = claims.findById(attemptId).orElseThrow(() -> lostRace);
            return sameOrRefused(winner, sessionId, commitSha);
        }
    }

    /**
     * Records that the Git relay saw the sealed commit of a claim accepted. Repeating it for an already confirmed
     * claim of the same session is a no-op.
     * @param attemptId the attempt
     * @param sessionId the session bound to the claim
     * @param uploadId the claim
     * @throws DeadlineUploadRefusedException when the claim, the session, the attempt or the time does not match
     */
    @Transactional
    public void confirmAccepted(String attemptId, UUID sessionId, UUID uploadId) {
        // The attempt row lock orders this against the locked choice of the deadline freeze (withLockedClaim):
        // either the freeze sees this confirmation, or this sees the attempt frozen and refuses.
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE));
        DeadlineUploadClaimEntity claim = claims.findById(attemptId)
                .filter(found -> found.getSessionId().equals(sessionId) && found.getUploadId().equals(uploadId))
                .orElseThrow(() -> new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE));
        if (claim.getConfirmedAt() != null) {
            return;
        }
        Instant now = clock.instant();
        if (!now.isBefore(claim.getUploadUntil())) {
            throw new DeadlineUploadRefusedException(Reason.OUTSIDE_WINDOW);
        }
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE);
        }
        currentSession(attemptId, sessionId);
        if (claims.confirm(attemptId, sessionId, uploadId, now) == 0
                && claims.findById(attemptId).map(DeadlineUploadClaimEntity::getConfirmedAt).isEmpty()) {
            throw new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE);
        }
    }

    /**
     * Runs the final choice of the deadline freeze while the attempt row is locked, with the claim read fresh under
     * that lock, so a confirmation committed inside the window is never missed. The decision must not reach the
     * provider; it runs in this transaction, which also holds the freeze it makes.
     * @param attemptId the attempt
     * @param decision what to do with the claim, read under the lock
     * @param <T> the result of the decision
     * @return the result of the decision
     */
    @Transactional
    public <T> T withLockedClaim(String attemptId, Function<Optional<DeadlineUploadClaimEntity>, T> decision) {
        attempts.findByIdForUpdate(attemptId);
        return decision.apply(claims.findById(attemptId));
    }

    /**
     * Finds the pending claim a Git receive of the session may deliver now. Token and device proof checks belong to
     * the Git layer; this only says whether the deadline authority still stands.
     * @param attemptId the attempt
     * @param sessionId the session of the Git request
     * @param uploadId the claim the request names
     * @param now the instant of the request
     * @return the claim, empty when the request may not deliver it
     */
    public Optional<DeadlineUploadClaim> findAuthorizedUpload(String attemptId, UUID sessionId, UUID uploadId,
            Instant now) {
        return pendingClaim(attemptId, sessionId, now)
                .filter(claim -> claim.getUploadId().equals(uploadId))
                .map(DeadlineUploadClaim::of);
    }

    /**
     * Tells whether the session may get a Git device proof challenge after the deadline, to deliver its pending
     * claim. A proof alone grants no write.
     * @param attemptId the attempt
     * @param sessionId the session asking
     * @param now the instant of the request
     * @return true while a pending claim of the session is inside its window
     */
    public boolean canIssueGitProof(String attemptId, UUID sessionId, Instant now) {
        return pendingClaim(attemptId, sessionId, now).isPresent();
    }

    private Optional<DeadlineUploadClaimEntity> pendingClaim(String attemptId, UUID sessionId, Instant now) {
        if (!windows.enabled() || attemptId == null || sessionId == null || now == null) {
            return Optional.empty();
        }
        Optional<DeadlineUploadClaimEntity> claim = claims.findById(attemptId)
                .filter(found -> found.getSessionId().equals(sessionId) && found.getConfirmedAt() == null);
        if (claim.isEmpty()) {
            return Optional.empty();
        }
        Optional<AttemptEntity> attempt = attempts.findById(attemptId);
        Optional<AssessmentSessionEntity> session = sessions.activeOf(attemptId)
                .filter(active -> active.getId().equals(sessionId))
                .filter(active -> now.isBefore(active.getTokenExpiresAt()));
        if (attempt.isEmpty() || session.isEmpty()) {
            return Optional.empty();
        }
        boolean inside = uploadWindowOf(attempt.get(), session.get()).filter(window -> window.contains(now)).isPresent()
                && now.isBefore(claim.get().getUploadUntil());
        return inside ? claim : Optional.empty();
    }

    // The attempt qualifies, the session is its current opted-in one and the clock is inside the window.
    private Instant requireClaimable(String attemptId, UUID sessionId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE));
        AssessmentSessionEntity session = currentSession(attemptId, sessionId);
        Window window = uploadWindowOf(attempt, session)
                .orElseThrow(() -> new DeadlineUploadRefusedException(Reason.NOT_ELIGIBLE));
        if (!window.contains(clock.instant())) {
            throw new DeadlineUploadRefusedException(Reason.OUTSIDE_WINDOW);
        }
        return window.endsAt();
    }

    private AssessmentSessionEntity currentSession(String attemptId, UUID sessionId) {
        return sessions.activeOf(attemptId)
                .filter(active -> active.getId().equals(sessionId))
                .orElseThrow(() -> new DeadlineUploadRefusedException(Reason.SESSION_NOT_CURRENT));
    }

    private static DeadlineUploadClaim sameOrRefused(DeadlineUploadClaimEntity claim, UUID sessionId,
            String commitSha) {
        if (!claim.getSessionId().equals(sessionId) || !claim.getCommitSha().equals(commitSha)) {
            throw new DeadlineUploadRefusedException(Reason.ALREADY_CLAIMED);
        }
        return DeadlineUploadClaim.of(claim);
    }

    // Only a ready, activated Git practice attempt that submits at an academic deadline, with no late window.
    private static boolean eligible(AttemptEntity attempt) {
        return !attempt.isTechnicallyAborted()
                && attempt.isWorkspaceReady()
                && !attempt.awaitsActivation()
                && isRecordedPractice(attempt.getAttemptMode())
                && AttemptEntity.TIME_LIMIT_SUBMIT.equals(attempt.getOnTimeLimit())
                && attempt.getDeadline() != null
                && !attempt.acceptsLateDelivery()
                && !attempt.solvedInBrowser()
                && !attempt.answersInGitWithPinnedKey();
    }

    // Only an explicitly recorded PRACTICE: a missing mode never opens the deadline upload.
    private static boolean isRecordedPractice(String mode) {
        return mode != null && !mode.isBlank() && AttemptMode.of(mode) == AttemptMode.PRACTICE;
    }

    /**
     * A reserved deadline upload.
     * @param uploadId opaque identity of the claim
     * @param commitSha the sealed commit
     * @param uploadUntil end of the upload window
     */
    public record DeadlineUploadClaim(UUID uploadId, String commitSha, Instant uploadUntil) {

        static DeadlineUploadClaim of(DeadlineUploadClaimEntity entity) {
            return new DeadlineUploadClaim(entity.getUploadId(), entity.getCommitSha(), entity.getUploadUntil());
        }
    }
}

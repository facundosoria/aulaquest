package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.DeadlineUploadClaimEntity;
import ar.edu.utn.frc.tup.p4.engine.feedback.PlatformDefaultLanguageProvider;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitSubmissionService;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptBranchHeadResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * Freezes one attempt whose deadline passed without a submit (SES-015). The frozen delivery is
 * the head of the delivery branch read from the provider at that moment, so work that was never
 * pushed is not part of it. When the provider cannot be read (failure or missing configuration)
 * nothing is frozen and the attempt stays open to be retried by the next sweep: the cached head is
 * never used. Only when the provider confirms that the branch holds nothing beyond its base is the
 * attempt closed without a delivery. The freeze itself is the atomic, idempotent transition of
 * {@link AttemptFreezeService}, so running this twice, or from two instances, freezes once.
 *
 * <p>This service is deliberately not transactional: the provider is reached outside any database
 * transaction, the freeze commits in its own, and the evidence event and the evaluation dispatch
 * only happen after that commit. A failure of either never undoes the freeze.
 *
 * <p>It is the single place that decides how each kind of attempt closes when its time is up (desktop, SQL in
 * Git, VPCR, inline, failed workspace and the {@code CLOSE} policy), so its branches stay together on purpose.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class DeadlineFreezeService {

    /** What happened to an attempt the job looked at. */
    public enum Outcome {

        /** This call froze it. */
        FROZEN,

        /** Its deadline has not passed (for example it was extended). */
        NOT_DUE,

        /** It was already frozen or submitted, so nothing was done. */
        ALREADY_FROZEN,

        /** The attempt does not exist anymore. */
        NOT_FOUND,

        /**
         * The workspace of the attempt is still being prepared in the background:
         * there is no branch to read yet, so the deadline freeze leaves the attempt
         * alone instead of retrying a provider call that cannot succeed. The
         * provisioning ends in READY or FAILED; a FAILED workspace is closed
         * without a delivery once the deadline passes.
         */
        NOT_READY,

        /** The provider head could not be read: nothing was frozen and the next sweep retries it. */
        HEAD_UNAVAILABLE
    }

    /** Attempts. */
    private final AttemptJpaRepository attempts;

    /** The deadline the session module uses to close the attempt. */
    private final AttemptDeadlinePort deadlines;

    /** The base commit of an attempt branch, to tell an empty delivery. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /** Reads the head of the delivery branch. */
    private final AttemptBranchHeadResolver heads;

    /** The atomic freeze transition. */
    private final AttemptFreezeService freezes;

    /** Appends {@code ATTEMPT_FROZEN} to the record of the attempt. */
    private final AttemptFrozenEvents frozenEvents;

    /** Sends the frozen commit to the evaluation. */
    private final DeadlineEvaluationDispatcher dispatcher;

    /** Freezes inline attempts with their last autosave; null without the module. */
    private InlineAttemptService inlineAttempts;

    /** Closes the SQL attempts answered in Git; null without the module. */
    private SqlGitSubmissionService sqlGitSubmissions;

    /** Cached platform default language, warmed before the locked freeze; null without the module. */
    private PlatformDefaultLanguageProvider platformLanguages;

    /** The automatic Desktop submission at the deadline; null in isolated unit tests. */
    private DeadlineUploadClaimService deadlineUploads;

    /**
     * Creates the service.
     * @param attemptRepository attempts
     * @param deadlinePort the deadline the session module uses to close the attempt
     * @param bindingRepository the base commit of an attempt branch
     * @param headResolver reads the head of the delivery branch
     * @param freezeService the atomic freeze transition
     * @param attemptFrozenEvents appends {@code ATTEMPT_FROZEN} to the record of the attempt
     * @param evaluationDispatcher sends the frozen commit to the evaluation
     */
    public DeadlineFreezeService(AttemptJpaRepository attemptRepository, AttemptDeadlinePort deadlinePort,
            AttemptTemplateBindingJpaRepository bindingRepository, AttemptBranchHeadResolver headResolver,
            AttemptFreezeService freezeService, AttemptFrozenEvents attemptFrozenEvents,
            DeadlineEvaluationDispatcher evaluationDispatcher) {
        this.attempts = attemptRepository;
        this.deadlines = deadlinePort;
        this.bindings = bindingRepository;
        this.heads = headResolver;
        this.freezes = freezeService;
        this.frozenEvents = attemptFrozenEvents;
        this.dispatcher = evaluationDispatcher;
    }

    /**
     * Wires the inline attempts, frozen with their last autosave instead of a
     * provider head. Optional so isolated unit tests can build this service.
     * @param inlineAttemptService the inline attempt use cases
     */
    @Autowired(required = false)
    public void setInlineAttempts(InlineAttemptService inlineAttemptService) {
        this.inlineAttempts = inlineAttemptService;
    }

    /**
     * Wires the close of the SQL attempts answered in Git, frozen on their last saved commit. Optional so isolated
     * unit tests can build this service.
     * @param submissions the close of those attempts
     */
    @Autowired(required = false)
    public void setSqlGitSubmissions(SqlGitSubmissionService submissions) {
        this.sqlGitSubmissions = submissions;
    }

    /**
     * Wires the cached platform default language, refreshed here outside any transaction so the locked freeze never
     * waits for Backoffice. Optional so isolated unit tests can build this service.
     * @param languages the cached platform default language
     */
    @Autowired(required = false)
    public void setPlatformDefaultLanguage(PlatformDefaultLanguageProvider languages) {
        this.platformLanguages = languages;
    }

    /**
     * Wires the automatic Desktop submission at the deadline, so an opted-in attempt waits for its sealed commit.
     * Optional so isolated unit tests can build this service.
     * @param uploads the deadline upload authority
     */
    @Autowired(required = false)
    public void setDeadlineUploads(DeadlineUploadClaimService uploads) {
        this.deadlineUploads = uploads;
    }

    /**
     * Freezes the attempt when its deadline passed and nobody froze it yet.
     * @param attemptId the attempt
     * @param now the current moment
     * @return what happened to the attempt
     */
    @SuppressWarnings("PMD.CognitiveComplexity")
    public Outcome freezeIfDue(String attemptId, Instant now) {
        Optional<AttemptEntity> found = attempts.findByIdWithChallengeType(attemptId);
        if (found.isEmpty()) {
            return Outcome.NOT_FOUND;
        }
        AttemptEntity attempt = found.get();
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            return Outcome.ALREADY_FROZEN;
        }
        if (attempt.isTechnicallyAborted()) {
            // A technical abort is the terminal close: no academic freeze event may be emitted for it.
            return Outcome.ALREADY_FROZEN;
        }
        boolean failedWorkspace = attempt.getProvisioningStatus() == ProvisioningStatus.FAILED;
        if (!attempt.isWorkspaceReady() && !failedWorkspace) {
            // Still being prepared: the provisioning ends in READY or FAILED, so the next sweeps decide it.
            log.debug("Attempt {} is not ready yet ({}): the deadline freeze skips it", attemptId,
                    attempt.getProvisioningStatus());
            return Outcome.NOT_READY;
        }
        Optional<Instant> due = deadlines.closeAtOf(attempt);
        if (due.isEmpty()) {
            log.debug("Attempt {} has no deadline: never due for the freeze", attemptId);
            return Outcome.NOT_DUE;
        }
        if (now.isBefore(due.get())) {
            return Outcome.NOT_DUE;
        }
        // The delivery is recorded at the instant the time was up, not when this sweep ran: a later instant would
        // make Motor see an on-time freeze as a late delivery.
        Instant closedAt = due.get();
        // Outside any transaction: the freeze that follows only reads the cached platform language under its lock.
        if (platformLanguages != null) {
            platformLanguages.warm(attempt.getOrganizationId());
        }
        if (attempt.answersInGitWithPinnedKey() && sqlGitSubmissions != null) {
            return closeSqlGit(attempt, failedWorkspace, closedAt);
        }
        if (failedWorkspace && !attempt.solvedInBrowser() && attempt.closesWithoutDeliveryAtLimit()) {
            return closeByPolicy(attemptId, closedAt);
        }
        if (failedWorkspace) {
            return freezeWithoutDelivery(attemptId, closedAt);
        }
        if (isVpcr(attempt)) {
            return freezeVpcrAtDeadline(attemptId, closedAt);
        }
        if (attempt.answersInDatabase() && inlineAttempts != null) {
            return inlineAttempts.closeAtDeadline(attemptId, closedAt) ? Outcome.FROZEN : Outcome.ALREADY_FROZEN;
        }
        if (attempt.closesWithoutDeliveryAtLimit()) {
            return closeByPolicy(attemptId, closedAt);
        }
        Head head;
        try {
            Optional<Head> uploaded = deadlineUploadHead(attempt, now);
            if (uploaded.isPresent() && uploaded.get().source() == null) {
                return Outcome.NOT_DUE;
            }
            head = uploaded.isPresent() ? uploaded.get() : chooseHead(attempt);
        } catch (HeadUnavailableException unreadable) {
            return Outcome.HEAD_UNAVAILABLE;
        }
        if (head.source() == FreezeHeadSource.DEADLINE_FALLBACK || head.source() == FreezeHeadSource.DEADLINE_UPLOAD) {
            return freezeClaimed(attemptId, head, closedAt);
        }
        return freezeHead(attemptId, head, closedAt);
    }

    /**
     * Freezes a claimed attempt with the claim read again under the attempt lock, in the same transaction as the
     * freeze: a confirmation committed inside the window between the first read and this lock wins over the
     * fallback, and a confirmation that comes after the freeze finds the attempt frozen and is refused.
     * @param attemptId the attempt
     * @param chosen the head chosen from the first read
     * @param closedAt the instant its time was up
     * @return frozen, or already frozen when another caller won the race
     */
    private Outcome freezeClaimed(String attemptId, Head chosen, Instant closedAt) {
        Head head;
        try {
            head = deadlineUploads.withLockedClaim(attemptId, claim -> {
                Head locked = claim.filter(found -> found.getConfirmedAt() != null)
                        .filter(found -> !isBase(attemptId, found.getCommitSha()))
                        .map(found -> new Head(found.getCommitSha(), FreezeHeadSource.DEADLINE_UPLOAD))
                        .orElse(chosen);
                freezes.freezeAtDeadline(attemptId, locked.sha(), locked.source().name(), closedAt);
                return locked;
            });
        } catch (AttemptAlreadyExecutedException lostRace) {
            return Outcome.ALREADY_FROZEN;
        }
        return afterFreeze(attemptId, head, closedAt);
    }

    /**
     * The delivery of an attempt with an automatic Desktop submission at the deadline. With a claim, only its
     * sealed commit (confirmed by the Git relay, or read as the exact provider head) or the fallback read before
     * the claim was stored can be frozen; a ref read after the deadline that is neither is never used. Without a
     * claim, an opted-in attempt waits until the end of its upload window and then closes as before.
     * @param attempt the attempt
     * @param now the current moment
     * @return the head to freeze; a head without a source to keep waiting; empty for the ordinary path
     */
    private Optional<Head> deadlineUploadHead(AttemptEntity attempt, Instant now) {
        if (deadlineUploads == null) {
            return Optional.empty();
        }
        Optional<DeadlineUploadClaimEntity> found = deadlineUploads.claimOf(attempt.getId());
        if (found.isEmpty()) {
            boolean waiting = deadlineUploads.uploadUntilOf(attempt).filter(now::isBefore).isPresent();
            return waiting ? Optional.of(new Head(null, null)) : Optional.empty();
        }
        DeadlineUploadClaimEntity claim = found.get();
        if (isBase(attempt.getId(), claim.getCommitSha())) {
            return Optional.of(fallbackOf(claim));
        }
        Head uploaded = new Head(claim.getCommitSha(), FreezeHeadSource.DEADLINE_UPLOAD);
        if (claim.getConfirmedAt() != null) {
            return Optional.of(uploaded);
        }
        if (!now.isBefore(claim.getUploadUntil()) || !deadlineUploads.isInsideWindow(claim)) {
            // Past the bound only the durable confirmation of the Git relay counts: a ref read now could show a
            // push that landed after the window.
            return Optional.of(fallbackOf(claim));
        }
        boolean arrived;
        try {
            // Only the exact sealed commit counts: Git accepts nothing else for this attempt after the deadline.
            arrived = claim.getCommitSha().equals(readHead(attempt).sha());
        } catch (HeadUnavailableException unreadable) {
            return Optional.of(new Head(null, null));
        }
        // The read itself may end after the bound: the clock is read again before trusting it.
        return arrived && deadlineUploads.isInsideWindow(claim) ? Optional.of(uploaded)
                : Optional.of(new Head(null, null));
    }

    private static Head fallbackOf(DeadlineUploadClaimEntity claim) {
        return new Head(claim.getFallbackSha(), FreezeHeadSource.DEADLINE_FALLBACK);
    }

    private Outcome freezeHead(String attemptId, Head head, Instant closedAt) {
        try {
            freezes.freezeAtDeadline(attemptId, head.sha(), head.source().name(), closedAt);
        } catch (AttemptAlreadyExecutedException lostRace) {
            return Outcome.ALREADY_FROZEN;
        }
        return afterFreeze(attemptId, head, closedAt);
    }

    // After the freeze committed: the evidence event and the evaluation, which never undo it.
    private Outcome afterFreeze(String attemptId, Head head, Instant closedAt) {
        log.info("Attempt {} frozen by its deadline: head source {}, delivery {}", attemptId, head.source(),
                head.sha() == null ? "none" : "present");
        frozenEvents.appendDeadlineFreeze(attemptId, head.sha());
        if (head.sha() != null) {
            dispatcher.dispatch(attemptId, head.sha(), closedAt);
        }
        return Outcome.FROZEN;
    }

    /**
     * Closes a desktop attempt whose time-limit policy is {@code CLOSE}: frozen without a delivery, nothing is
     * dispatched and Motor is not told, so its own sweep closes its attempt as expired.
     * @param attemptId the attempt id
     * @param closedAt the instant its time was up
     * @return frozen, or already frozen when a submit won the race
     */
    private Outcome closeByPolicy(String attemptId, Instant closedAt) {
        try {
            freezes.closeWithoutDeliveryAtLimit(attemptId, closedAt);
        } catch (AttemptAlreadyExecutedException lostRace) {
            return Outcome.ALREADY_FROZEN;
        }
        log.info("Attempt {} closed by its time-limit policy without a delivery", attemptId);
        frozenEvents.appendDeadlineFreeze(attemptId, null);
        return Outcome.FROZEN;
    }

    /**
     * Closes a VPCR attempt without sending it to the inline grader or Git.
     * @param attemptId the attempt id
     * @param closedAt the instant its time was up, recorded as the freeze instant
     * @return frozen, or already frozen when another caller won the race
     */
    private Outcome freezeVpcrAtDeadline(String attemptId, Instant closedAt) {
        try {
            freezes.freezeAtDeadline(attemptId, null, FreezeHeadSource.NO_COMMIT.name(), closedAt);
        } catch (AttemptAlreadyExecutedException lostRace) {
            return Outcome.ALREADY_FROZEN;
        }
        frozenEvents.appendDeadlineFreeze(attemptId, null);
        return Outcome.FROZEN;
    }

    /**
     * Resolves whether the attempt belongs to the VPCR flow.
     * @param attempt the attempt with its challenge type loaded
     * @return true for VPCR attempts
     */
    private static boolean isVpcr(AttemptEntity attempt) {
        if (attempt.getPracticalChallenge() == null
                || attempt.getPracticalChallenge().getChallengeType() == null) {
            return false;
        }
        return PracticalChallengeCatalog.typeOfId(
                attempt.getPracticalChallenge().getChallengeType().getId())
                .filter(type -> type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW)
                .isPresent();
    }

    /**
     * Closes an overdue attempt whose workspace never became READY. There is no
     * repository to read, so the attempt closes exactly like an empty delivery:
     * frozen with head source {@code NO_COMMIT} and no commit, instead of staying
     * IN_PROGRESS forever and being found again by every sweep.
     * @param attemptId the attempt
     * @param closedAt the instant its time was up, recorded as the freeze instant
     * @return FROZEN, or ALREADY_FROZEN when another caller froze it first
     */
    private Outcome freezeWithoutDelivery(String attemptId, Instant closedAt) {
        try {
            freezes.freezeAtDeadline(attemptId, null, FreezeHeadSource.NO_COMMIT.name(), closedAt);
        } catch (AttemptAlreadyExecutedException lostRace) {
            return Outcome.ALREADY_FROZEN;
        }
        log.info("Attempt {} frozen by its deadline: its workspace failed, so it closes without a delivery",
                attemptId);
        frozenEvents.appendDeadlineFreeze(attemptId, null);
        return Outcome.FROZEN;
    }

    // An SQL attempt whose answer lives in Git is frozen on the last saved commit and graded from its snapshot.
    // If the provider does not answer or there is no capacity to grade, nothing is frozen: the sweep retries it.
    private Outcome closeSqlGit(AttemptEntity attempt, boolean failedWorkspace, Instant closedAt) {
        Head head;
        try {
            head = failedWorkspace ? new Head(null, FreezeHeadSource.NO_COMMIT) : chooseHead(attempt);
        } catch (HeadUnavailableException unreadable) {
            return Outcome.HEAD_UNAVAILABLE;
        }
        try {
            sqlGitSubmissions.closeAtDeadline(attempt, head.sha(), head.source().name(), closedAt);
        } catch (AttemptAlreadyExecutedException lostRace) {
            return Outcome.ALREADY_FROZEN;
        } catch (ProviderTransientException unreachable) {
            log.error("Files of attempt {} could not be read at its deadline: retried by the next sweep",
                    attempt.getId());
            return Outcome.HEAD_UNAVAILABLE;
        }
        log.info("Attempt {} frozen by its deadline: head source {}, delivery {}", attempt.getId(), head.source(),
                head.sha() == null ? "none" : "present");
        frozenEvents.appendDeadlineFreeze(attempt.getId(), head.sha());
        return Outcome.FROZEN;
    }

    private Head chooseHead(AttemptEntity attempt) {
        Head head = readHead(attempt);
        if (head.sha() != null && isBase(attempt.getId(), head.sha())) {
            return new Head(null, FreezeHeadSource.NO_COMMIT);
        }
        return head;
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private Head readHead(AttemptEntity attempt) {
        try {
            return heads.resolveHead(attempt.getId())
                    .map(sha -> new Head(sha, FreezeHeadSource.PROVIDER_HEAD))
                    .orElseGet(() -> new Head(null, FreezeHeadSource.NO_COMMIT));
        } catch (RuntimeException failure) {
            log.error("Head of attempt {} could not be read ({}): it stays open and is retried by the next sweep",
                    attempt.getId(), failure.getClass().getSimpleName());
            throw new HeadUnavailableException(failure);
        }
    }

    private boolean isBase(String attemptId, String sha) {
        return bindings.findById(attemptId).map(AttemptTemplateBindingEntity::getWorkspaceCommitSha)
                .filter(sha::equals).isPresent();
    }

    /**
     * The frozen delivery: a sha, or none, and where it came from.
     * @param sha the frozen commit, null when the attempt closes without a delivery
     * @param source where it came from
     */
    private record Head(String sha, FreezeHeadSource source) {
    }

    /** The provider head could not be read; internal signal that keeps the attempt retryable. */
    private static final class HeadUnavailableException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        HeadUnavailableException(Throwable cause) {
            super(cause);
        }
    }
}

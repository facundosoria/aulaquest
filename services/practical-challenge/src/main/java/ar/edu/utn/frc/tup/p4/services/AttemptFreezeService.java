package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenRevokerPort;
import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityJobPort;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackLanguageResolver;
import ar.edu.utn.frc.tup.p4.engine.feedback.PlatformDefaultLanguageProvider;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.llm.outbox.AttemptClosedOutboxService;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Freezes an attempt as submitted, atomically. This is the only place an
 * attempt transitions out of {@link AttemptStatus#IN_PROGRESS}: every
 * submission pathway (sandbox execution, workspace submit) must go through
 * it, so the "one submission" guarantee holds regardless of which pathway a
 * student used.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public class AttemptFreezeService {

    /** Head source of a freeze without a delivery commit. */
    private static final String NO_COMMIT = "NO_COMMIT";

    /** Time source of the wall-clock freeze instant. */
    private Clock clock = Clock.systemUTC();

    /**
     * Attempt repository.
     */
    private final AttemptJpaRepository attemptRepository;

    /** Validates and pins legacy rubrics before either submission transition. */
    @Autowired
    private EvaluationRubricService rubrics;

    /**
     * Publishes the {@code AttemptFinalized} event once the attempt is
     * frozen: this is the single, atomic transition every submission
     * pathway goes through (see the class Javadoc), so it is the
     * unambiguous trigger point for that event.
     */
    private final EventPublisher eventPublisher;

    /**
     * Durable publisher boundary for the LLM evaluation request.
     */
    private final AttemptClosedOutboxService attemptClosedOutboxService;

    /** Best-effort revocation of the Users assessment token. */
    private final AssessmentTokenRevocation tokenRevocation;

    /** Registers the delivered commit for the similarity comparison; null where the module is absent. */
    private SimilarityJobPort similarityJobs;

    /** Calcula y guarda el perfil de uso de IA al cerrar; null donde el modulo no esta. */
    private ClosedAttemptProfileRecorder profileRecorder;

    /** Cached platform default language (SYS-01); null where the module is not wired. */
    private PlatformDefaultLanguageProvider platformLanguages;

    /**
     * Creates the production service.
     * @param repository attempt repository
     * @param publisher existing platform publisher
     * @param outboxService LLM outbox writer
     * @param tokenRevoker Users assessment token revocation boundary
     */
    @Autowired
    public AttemptFreezeService(AttemptJpaRepository repository, EventPublisher publisher,
            @Nullable AttemptClosedOutboxService outboxService,
            ObjectProvider<AssessmentAccessTokenRevokerPort> tokenRevoker) {
        this.attemptRepository = repository;
        this.eventPublisher = publisher;
        this.attemptClosedOutboxService = outboxService;
        this.tokenRevocation = new AssessmentTokenRevocation(tokenRevoker);
    }

    /**
     * Compatibility constructor used by deadline freeze tests.
     * @param repository attempt repository
     * @param publisher existing platform publisher
     * @param outboxService LLM outbox writer
     */
    public AttemptFreezeService(AttemptJpaRepository repository, EventPublisher publisher,
            @Nullable AttemptClosedOutboxService outboxService) {
        this(repository, publisher, outboxService, null);
    }
    /**
     * Compatibility constructor used by isolated legacy unit tests.
     * @param repository attempt repository
     * @param publisher existing platform publisher
     */
    public AttemptFreezeService(AttemptJpaRepository repository, EventPublisher publisher) {
        this(repository, publisher, null, null);
    }

    /**
     * Wires the similarity job registration. Optional so isolated unit tests can build this service without it.
     * @param port the registration port
     */
    @Autowired(required = false)
    public void setSimilarityJobs(SimilarityJobPort port) {
        this.similarityJobs = port;
    }

    /**
     * Cablea el perfil de uso de IA. Opcional para que los tests unitarios aislados construyan este servicio sin el.
     * @param service el servicio del perfil
     */
    @Autowired(required = false)
    public void setAiUsageProfiles(AiUsageProfileService service) {
        this.profileRecorder = new ClosedAttemptProfileRecorder(service);
    }

    /**
     * Wires the cached platform default language ({@code SYS-01}) used when the closing request carries no
     * {@code Accept-Language}. Optional so isolated unit tests can build this service without it.
     * @param provider cached platform default language
     */
    @Autowired(required = false)
    public void setPlatformDefaultLanguage(PlatformDefaultLanguageProvider provider) {
        this.platformLanguages = provider;
    }

    /**
     * Registers a delivered commit for the similarity comparison, in the transaction that froze the attempt. The
     * port never throws, so a failure there cannot break the delivery.
     * @param attempt the just-frozen attempt
     */
    private void registerSimilarity(AttemptEntity attempt) {
        if (similarityJobs != null && attempt.getSubmittedSha() != null) {
            similarityJobs.register(attempt);
        }
    }

    /**
     * Freezes an attempt as submitted; the row is locked so two concurrent
     * callers serialize and only the first one succeeds. A row whose workspace is
     * still being prepared (or failed) is refused here as well, so the guard does
     * not depend on every caller remembering it.
     * @param attemptId the id of the attempt to freeze
     * @param commitSha the sha of the delivered revision, may be null
     * @return the instant the attempt was frozen
     * @throws AttemptNotFoundException when the attempt does not exist
     * @throws AttemptAlreadyExecutedException when not in progress
     * @throws ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException
     *         when the student workspace is not READY
     */
    @Transactional
    public Instant freeze(String attemptId, String commitSha) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));

        if (!attempt.isWorkspaceReady()) {
            throw new WorkspaceNotReadyException(attemptId, attempt.getProvisioningStatus());
        }

        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AttemptAlreadyExecutedException(attemptId);
        }

        rubrics.pinBeforeSubmission(attempt);
        attempt.recordSubmission(commitSha);
        captureFeedbackLanguage(attempt);
        attempt.recordDispatchIntent();
        attemptRepository.save(attempt);
        tokenRevocation.afterCommit(attemptId);
        enqueueLlmOutbox(attempt);
        if (profileRecorder != null) {
            profileRecorder.afterCommit(attemptId);
        }
        registerSimilarity(attempt);
        eventPublisher.publishAttemptFinalized(
                new AttemptFinalizedPayload(attemptId, attempt.getSubmissionDatetime()));
        return attempt.getSubmissionDatetime();
    }


    /**
     * Freezes an attempt whose deadline passed without a submit (SES-015), on the same atomic
     * transition as {@link #freeze}: the row is locked, only an attempt still in progress is
     * frozen, and {@code AttemptFinalized} plus the LLM outbox are written exactly once. The
     * attempt is marked as frozen by the deadline so its close stays {@code EXPIRED}.
     * @param attemptId the id of the attempt to freeze
     * @param commitSha the sha of the frozen head, null when the attempt closes without a delivery
     * @param headSource where the sha came from, for the audit trail
     * @param frozenAt the instant of the freeze
     * @throws AttemptNotFoundException when the attempt does not exist
     * @throws AttemptAlreadyExecutedException when it is no longer in progress
     */
    @Transactional
    public void freezeAtDeadline(String attemptId, String commitSha, String headSource, Instant frozenAt) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));

        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AttemptAlreadyExecutedException(attemptId);
        }

        if (commitSha != null) {
            rubrics.pinBeforeSubmission(attempt);
        }
        attempt.recordDeadlineFreeze(commitSha, headSource, frozenAt);
        attempt.recordFrozenAt(clock.instant());
        captureFeedbackLanguage(attempt);
        attemptRepository.save(attempt);
        enqueueLlmOutbox(attempt);
        if (profileRecorder != null) {
            profileRecorder.afterCommit(attemptId);
        }
        registerSimilarity(attempt);
        eventPublisher.publishAttemptFinalized(
                new AttemptFinalizedPayload(attemptId, attempt.getSubmissionDatetime()));
    }

    /**
     * Closes an attempt whose time-limit policy is {@code CLOSE} when its time is up: it is frozen without a
     * delivery and nothing reaches Motor, the grader or the similarity check. Motor closes its own attempt as
     * expired, so publishing {@code ATTEMPT_FINALIZED} here would turn the close into an on-time delivery.
     * @param attemptId the attempt
     * @param closedAt the instant its time was up
     * @throws AttemptNotFoundException when the attempt does not exist
     * @throws AttemptAlreadyExecutedException when it is no longer in progress
     */
    @Transactional
    public void closeWithoutDeliveryAtLimit(String attemptId, Instant closedAt) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AttemptAlreadyExecutedException(attemptId);
        }
        attempt.recordDeadlineFreeze(null, NO_COMMIT, closedAt);
        attemptRepository.save(attempt);
    }

    /**
     * Freezes an SQL attempt answered in Git on the same atomic transition as {@link #freeze}, on the commit that
     * was delivered. Unlike a workspace attempt it leaves nothing for the Sandbox: it is graded from the snapshot of
     * its answer, in the transaction of the caller.
     * @param attemptId the id of the attempt to freeze
     * @param commitSha the frozen commit, null when the deadline closes an attempt that has none
     * @param deadlineHeadSource the head source of a deadline freeze, null on submit
     * @param frozenAt the instant of a deadline freeze, null for a submit
     * @return the frozen attempt
     */
    @Transactional
    public AttemptEntity freezeSqlGit(String attemptId, String commitSha, String deadlineHeadSource,
            Instant frozenAt) {
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AttemptAlreadyExecutedException(attemptId);
        }
        if (deadlineHeadSource == null) {
            attempt.recordSubmission(commitSha);
        } else {
            attempt.recordDeadlineFreeze(commitSha, deadlineHeadSource, frozenAt);
        }
        captureFeedbackLanguage(attempt);
        // It is graded from the pinned key and the snapshot: there is no repository to send to the Sandbox.
        attempt.clearDispatchIntent();
        AttemptEntity saved = attemptRepository.save(attempt);
        if (deadlineHeadSource == null) {
            tokenRevocation.afterCommit(attemptId);
        }
        enqueueLlmOutbox(saved);
        registerSimilarity(saved);
        eventPublisher.publishAttemptFinalized(
                new AttemptFinalizedPayload(attemptId, saved.getSubmissionDatetime()));
        return saved;
    }

    /**
     * Freezes an inline attempt on the same atomic transition as {@link #freeze}.
     * @param attemptId the id of the attempt to freeze
     * @param deadlineHeadSource the head source of a deadline freeze, null on submit
     * @param frozenAt the instant of a deadline freeze, null for a submit
     * @return the frozen attempt
     */
    @Transactional
    public AttemptEntity freezeInline(String attemptId, String deadlineHeadSource, Instant frozenAt) {
        // The row is locked, only an attempt still in progress is frozen, and
        // AttemptFinalized plus the LLM outbox are written once. An inline
        // attempt has no commit, so nothing is left for the Sandbox dispatch
        // and no rubric is pinned: it is graded by rules right after.
        // Throws AttemptNotFoundException when the attempt does not exist and
        // AttemptAlreadyExecutedException when it is no longer in progress.
        AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new AttemptAlreadyExecutedException(attemptId);
        }
        if (deadlineHeadSource == null) {
            attempt.recordSubmission(null);
        } else {
            attempt.recordDeadlineFreeze(null, deadlineHeadSource, frozenAt);
        }
        captureFeedbackLanguage(attempt);
        AttemptEntity saved = attemptRepository.save(attempt);
        if (deadlineHeadSource == null) {
            tokenRevocation.afterCommit(attemptId);
        }
        enqueueLlmOutbox(saved);
        eventPublisher.publishAttemptFinalized(
                new AttemptFinalizedPayload(attemptId, saved.getSubmissionDatetime()));
        return saved;
    }

    private void captureFeedbackLanguage(AttemptEntity attempt) {
        attempt.recordFeedbackLanguage(FeedbackLanguageResolver.resolveWithoutBlocking(
                attempt.getOrganizationId(), platformLanguages));
    }

    /**
     * Records the durable {@code ATTEMPT_CLOSED} event for the LLM evaluation
     * pipeline. A failure here (a transient DB hiccup, a serialization edge
     * case) must never roll back the submission itself: the attempt freezing
     * atomically is the guarantee every pathway depends on, while the LLM
     * evaluation is a downstream, best-effort concern. The Motor-facing
     * {@link EventPublisher#publishAttemptFinalized} makes the opposite
     * trade-off on purpose: it joins this same transaction, because an attempt
     * Motor never learns about stalls the attempt on its side. A lost outbox
     * row here means a missed LLM score, not a student unable to submit.
     * @param attempt the just-frozen attempt
     */
    private void enqueueLlmOutbox(AttemptEntity attempt) {
        if (isVpcr(attempt)) {
            log.debug("Skipping the ATTEMPT_CLOSED outbox event for VPCR attempt {}",
                    attempt.getId());
            return;
        }
        if (attemptClosedOutboxService == null) {
            return;
        }
        try {
            attemptClosedOutboxService.enqueue(attempt);
        } catch (RuntimeException failure) {
            log.warn("Failed to enqueue the ATTEMPT_CLOSED outbox event for attempt {}",
                    attempt.getId(), failure);
        }
    }

    /**
     * Tells whether an attempt belongs to a virtual peer code review challenge. VPCR attempts are never
     * sent to the LLM evaluation pipeline: their payload lacks a commit, sources, rubric, decision,
     * summary, comments, diff and snapshot, and the LLM integration is not available for them.
     * @param attempt the just-frozen attempt
     * @return true when the attempt is a VPCR one
     */
    private boolean isVpcr(AttemptEntity attempt) {
        return attempt.getPracticalChallenge() != null
                && attempt.getPracticalChallenge().getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(
                        attempt.getPracticalChallenge().getChallengeType().getId())
                        .filter(type -> type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW).isPresent();
    }


    /**
     * Wires the time source of the wall-clock freeze instant.
     * @param timeSource the clock
     */
    @Autowired(required = false)
    public void setClock(Clock timeSource) {
        if (timeSource != null) {
            this.clock = timeSource;
        }
    }
}

package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import org.springframework.beans.factory.annotation.Autowired;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.engine.dispatch.ComponentStackDispatch;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.application.TemplateComposition;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Owns the run of the hidden tests against the original code of a bug-fixing
 * challenge: it requests one each time the template is saved, hands it to the
 * runner of the sandbox mode, records its answer and tells whether attempts may
 * start.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class BugFixBaselineService {

    /** Organization ownership for professor-facing challenge operations. */
    private OrganizationAccess organizationAccess;

    /** Tells which challenges are web ones; absent in a unit-built service, which then reads the composition. */
    private ComponentStackDispatch componentStacks;

    /** Maximum records fetched per baseline sweep page. */
    private static final int DISPATCH_PAGE_SIZE = 100;

    /** Minimum interval between reads of a lost sandbox result. */
    private static final Duration RECOVERY_RETRY_AGE = Duration.ofMinutes(5);

    /** Reason of a run that no runner could take. */
    static final String NO_RUNNER = "No runner is configured for the sandbox mode";

    /** Reason of a run whose start failed unexpectedly. */
    static final String START_FAILED = "The run of the original code could not be started";

    /** Reason of an answer the sandbox could not grade. */
    static final String NOT_GRADED = "The sandbox could not grade the run of the original code";

    /** Reason of a run the sandbox cut short. */
    public static final String CUT_SHORT = "The original code ran out of time or memory before the tests ended";

    /** Reason of a run the sandbox failed. */
    public static final String SANDBOX_FAILED = "The sandbox failed while running the original code; run it again";

    /** Default maximum execution age, in minutes. */
    private static final int DEFAULT_MAX_RUN_MINUTES = 10;

    /** Deadline after which an unfinished run must become retryable. */
    @Value("${app.bug-fix.max-run-age:PT10M}")
    private Duration maxRunAge = Duration.ofMinutes(DEFAULT_MAX_RUN_MINUTES);

    /** Runs against the original code. */
    private final BugFixBaselineRepository baselines;

    /** Challenges. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Runner of the sandbox mode, absent when the mode has none. */
    private final ObjectProvider<BugFixBaselineRunner> runners;

    /** Publishes the request, so the run starts once the request is committed. */
    private final ApplicationEventPublisher events;

    /** Short transactions of their own, used while no transaction is open. */
    private final TransactionTemplate ownTransaction;

    /** Reads the template at the commits of a run, where its composition lives; may be null in a unit-built service. */
    private final WorkspaceService workspace;

    /**
     * Creates the service.
     * @param baselineRepository runs against the original code
     * @param challengeRepository challenges
     * @param runnerProvider runner of the sandbox mode
     * @param eventPublisher publishes the requests
     * @param transactionManager opens the short transactions
     * @param accessPolicy the access rule of the challenge
     * @param workspaceService template reader, which gives the composition of a web challenge
     */
    public BugFixBaselineService(BugFixBaselineRepository baselineRepository,
            PracticalChallengeJpaRepository challengeRepository, ObjectProvider<BugFixBaselineRunner> runnerProvider,
            ApplicationEventPublisher eventPublisher, PlatformTransactionManager transactionManager,
            ChallengeAccessPolicy accessPolicy, WorkspaceService workspaceService) {
        this.workspace = workspaceService;
        this.baselines = baselineRepository;
        this.challenges = challengeRepository;
        this.challengeAccess = accessPolicy;
        this.runners = runnerProvider;
        this.events = eventPublisher;
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Requests a run for the commits the template of a bug-fixing challenge has
     * now. Nothing is requested for another type, for a challenge without a
     * template commit, or when the last run is for the same commits and did not
     * fail. Runs in a transaction of its own, after the save committed, so a
     * failure here never undoes the save; the run starts once this commits.
     * @param challengeId the challenge whose template was saved
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void requestFor(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findByIdWithType(challengeId).orElse(null);
        if (challenge == null || !BugFixGrading.isBugFixing(challenge) || challenge.getVersionCommitSha() == null) {
            return;
        }
        Optional<BugFixBaselineEntity> last = baselines.findFirstByChallengeIdOrderByRequestedAtDesc(challengeId);
        if (last.isPresent() && last.get().getStatus() != BaselineStatus.FAILED
                && sameCommits(last.get(), challenge)) {
            return;
        }
        request(challenge);
    }

    /**
     * Requests a new run for the current commits of a challenge, whatever the
     * state of the last one. Only the creator of the challenge may ask.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the run requested, still pending
     */
    @Transactional
    public BugFixBaselineView rerun(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = editableBugFixing(challengeId, callerId);
        if (challenge.getVersionCommitSha() == null) {
            throw new BugFixBaselineException(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_BUG_FIX_TEMPLATE_NOT_SAVED,
                    "The template of challenge " + challengeId + " has not been saved yet");
        }
        return BugFixBaselineView.of(request(challenge));
    }

    /**
     * The last run requested for a challenge. Only its creator may read it.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the run
     */
    @Transactional(readOnly = true)
    public BugFixBaselineView latest(String challengeId, String callerId) {
        visibleBugFixing(challengeId, callerId);
        return baselines.findFirstByChallengeIdOrderByRequestedAtDesc(challengeId).map(BugFixBaselineView::of)
                .orElseThrow(() -> new BugFixBaselineException(HttpStatus.NOT_FOUND,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND,
                        "No run of the original code was requested for challenge " + challengeId));
    }

    /**
     * Refuses to start an attempt of a bug-fixing challenge with no ready run
     * for its current commits: the tests that grade it would not be known, or
     * would not detect the bug. A ready run for the same commits stays valid
     * while a later rerun of them is pending or failed. Any other type passes.
     * @param challenge the challenge being attempted, with its catalog row
     * @return exact ready reference, or null for another challenge type
     * @throws BugFixBaselineException when no run for the current commits is ready
     */
    public BugFixBaselineView requireReady(PracticalChallengeEntity challenge) {
        return requireReadyFor(challenge, challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
    }

    /**
     * Refuses to start an attempt of a bug-fixing challenge with no ready run for the given commits: those of the
     * publication revision the attempt is built from, which may be older than the current ones while the professor
     * edits a published challenge. Any other type passes.
     * @param challenge the challenge being attempted, with its catalog row
     * @param templateSha the template commit the attempt is built from
     * @param testsSha the tests commit the attempt is graded with
     * @return exact ready reference, or null for another challenge type
     * @throws BugFixBaselineException when no run for those commits is ready
     */
    public BugFixBaselineView requireReadyFor(PracticalChallengeEntity challenge, String templateSha,
            String testsSha) {
        if (!BugFixGrading.isBugFixing(challenge)) {
            return null;
        }
        Optional<BugFixBaselineEntity> ready = readyRun(challenge.getId(), templateSha, testsSha);
        if (ready.isPresent()) {
            return BugFixBaselineView.of(ready.get());
        }
        BugFixBaselineEntity latest = baselines.findFirstByChallengeIdOrderByRequestedAtDesc(challenge.getId())
                .orElse(null);
        BaselineStatus status = latest == null ? null : latest.getStatus();
        if (latest == null || !sameCommits(latest, templateSha, testsSha)) {
            status = BaselineStatus.FAILED;
        }
        throw new BugFixBaselineException(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                notReadyDetail(challenge.getId(), status));
    }

    /**
     * Tells whether a bug-fixing challenge has a ready run for its current commits, the same
     * rule {@link #requireReady} enforces, without throwing. Any other type passes.
     * @param challenge the challenge, with its catalog row
     * @return {@code true} when an attempt may start, {@code false} when no run for the current commits is ready
     */
    @Transactional(readOnly = true)
    public boolean isReady(PracticalChallengeEntity challenge) {
        return !BugFixGrading.isBugFixing(challenge) || readyRun(challenge.getId(), challenge.getVersionCommitSha(),
                challenge.getTestsVersionCommitSha()).isPresent();
    }

    /**
     * Tells whether any run was ever requested for a challenge, whatever its commits or state.
     * @param challengeId the challenge
     * @return {@code true} when at least one run exists
     */
    @Transactional(readOnly = true)
    public boolean hasRun(String challengeId) {
        return baselines.findFirstByChallengeIdOrderByRequestedAtDesc(challengeId).isPresent();
    }

    private Optional<BugFixBaselineEntity> readyRun(String challengeId, String templateSha, String testsSha) {
        return baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                challengeId, templateSha, testsSha, BaselineStatus.READY);
    }

    /**
     * Starts a requested run: reads what it needs in a short transaction, hands
     * it to the runner with no transaction open and records what the start gave
     * back in another short transaction. A failure is recorded on the run, never
     * thrown, since the request was already committed.
     * @param baselineId the run
     */
    public void dispatch(String baselineId) {
        Instant now = Instant.now();
        // Its own transaction: called after a commit, a joined one would already be closed.
        Integer claimed = ownTransaction.execute(
                status -> baselines.claimDispatch(UUID.fromString(baselineId), BaselineStatus.PENDING, now));
        if (claimed == null || claimed == 0) {
            return;
        }
        BaselineRun stored = ownTransaction.execute(status -> runOf(baselineId));
        if (stored == null) {
            return;
        }
        // The composition is read from the commits the row already stored, outside the transaction, so a web
        // challenge, or a console one that grades a frontend with its own stack, travels with its component stacks
        // and a restart derives them again.
        BaselineRun run = stored.toBuilder().composition(compositionOf(stored)).build();
        BaselineHandoff handoff;
        try {
            BugFixBaselineRunner runner = runners.getIfAvailable();
            handoff = runner == null ? BaselineHandoff.ended(BaselineOutcome.failed(NO_RUNNER)) : runner.start(run);
        } catch (RuntimeException failure) {
            log.warn("The original-code run {} of challenge {} could not start", baselineId, run.getChallengeId(), failure);
            handoff = BaselineHandoff.ended(BaselineOutcome.failed(START_FAILED));
        }
        BaselineHandoff started = handoff;
        ownTransaction.executeWithoutResult(status -> record(baselineId, started));
    }

    private CompositionDocument compositionOf(BaselineRun run) {
        // A console challenge reads it too: its composition may grade a frontend with a stack of its own.
        return TemplateComposition.read(workspace, run.getChallengeId(), run.getTemplateCommitSha(),
                run.getTestsCommitSha()).orElse(null);
    }

    /** Expires unconfirmed dispatches and requests throttled recovery of old results. */
    @Scheduled(fixedDelayString = "PT1M")
    public void retryUnrecordedDispatches() {
        List<String> challengeIds = challenges.findBugFixingChallengeIds();
        if (challengeIds.isEmpty()) {
            return;
        }
        List<BugFixBaselineEntity> missingIds = new ArrayList<>();
        Instant expiryCutoff = Instant.now().minus(maxRunAge);
        for (int page = 0; ; page++) {
            List<BugFixBaselineEntity> batch = baselines
                    .findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBeforeAndChallengeIdIn(
                            BaselineStatus.PENDING, expiryCutoff, challengeIds, PageRequest.of(page, DISPATCH_PAGE_SIZE));
            missingIds.addAll(batch);
            if (batch.size() < DISPATCH_PAGE_SIZE) {
                break;
            }
        }
        missingIds.forEach(this::expire);
        List<BugFixBaselineEntity> pending = new ArrayList<>();
        for (int page = 0; ; page++) {
            List<BugFixBaselineEntity> batch = baselines
                    .findAllByStatusAndSandboxExecutionIdIsNotNullAndChallengeIdIn(BaselineStatus.PENDING,
                            challengeIds, PageRequest.of(page, DISPATCH_PAGE_SIZE));
            pending.addAll(batch);
            if (batch.size() < DISPATCH_PAGE_SIZE) {
                break;
            }
        }
        Instant now = Instant.now();
        Instant recoveryCutoff = now.minus(RECOVERY_RETRY_AGE);
        pending.forEach(baseline -> {
            if (baseline.getRequestedAt().isBefore(now.minus(RECOVERY_RETRY_AGE))
                    && baselines.claimRecovery(baseline.getId(), BaselineStatus.PENDING, recoveryCutoff, now) > 0) {
                recoverSandboxResult(baseline);
            }
            expire(baseline);
        });
    }

    private boolean expire(BugFixBaselineEntity baseline) {
        if (baseline.getRequestedAt().plus(maxRunAge).isAfter(Instant.now())) {
            return false;
        }
        ownTransaction.executeWithoutResult(status -> baselines.findById(baseline.getId())
                .filter(BugFixBaselineEntity::isPending)
                .ifPresent(current -> current.complete(BaselineOutcome.failed(
                        "The original-code run did not finish before its deadline; run it again"), Instant.now())));
        return true;
    }

    private void recoverSandboxResult(BugFixBaselineEntity baseline) {
        try {
            events.publishEvent(new BugFixBaselineRecoveryRequested(baseline.getId().toString(),
                    baseline.getSandboxExecutionId()));
        } catch (RuntimeException failure) {
            log.warn("Could not schedule recovery of baseline {}", baseline.getId(), failure);
        }
    }

    /**
     * Whether a sandbox execution is a run against the original code still
     * waiting for its answer.
     * @param executionId the sandbox execution id
     * @return true for a pending run of this kind
     */
    @Transactional(readOnly = true)
    public boolean isAwaiting(String executionId) {
        return executionId != null && baselines.findBySandboxExecutionId(executionId)
                .map(BugFixBaselineEntity::isPending).orElse(false);
    }

    /**
     * Completes a baseline directly when the sandbox event beats id persistence.
     * @param correlationId the correlation identifier of the run
     * @param result the sandbox answer
     * @return true when a pending baseline was completed
     */
    @Transactional
    public boolean recordSandboxAnswerByCorrelation(String correlationId, SandboxResult result) {
        BaselineOutcome outcome = result.isGraded()
                ? BaselineOutcome.of(result.getRunnerResult())
                : BaselineOutcome.failed(NOT_GRADED + ": " + result.getUngradedFeedback());
        return recordOutcomeByCorrelation(correlationId, outcome);
    }

    /**
     * Completes a baseline by its request key when the sandbox event beats id persistence.
     * @param correlationId the correlation identifier of the run
     * @param outcome the outcome of the baseline run
     * @return true when a pending baseline was completed
     */
    @Transactional
    public boolean recordOutcomeByCorrelation(String correlationId, BaselineOutcome outcome) {
        if (correlationId == null || !correlationId.startsWith(BugFixBaselineRunner.CORRELATION_PREFIX)) {
            return false;
        }
        String baselineId = correlationId.substring(BugFixBaselineRunner.CORRELATION_PREFIX.length());
        try {
            BugFixBaselineEntity baseline = baselines.findById(UUID.fromString(baselineId)).orElse(null);
            if (baseline == null || !baseline.isPending()) {
                return false;
            }
            baseline.complete(outcome, Instant.now());
            return true;
        } catch (IllegalArgumentException invalidId) {
            log.warn("Invalid baseline correlation id {}", correlationId);
            return false;
        }
    }

    /**
     * Records the full answer of the sandbox for a run. An answer that could
     * not be graded makes the run fail with the sandbox's own explanation.
     * @param executionId the sandbox execution id
     * @param result the answer
     */
    @Transactional
    public void recordSandboxAnswer(String executionId, SandboxResult result) {
        if (result.isGraded()) {
            recordAnswer(executionId, BaselineOutcome.of(result.getRunnerResult()));
            return;
        }
        recordAnswer(executionId, BaselineOutcome.failed(NOT_GRADED + ": " + result.getUngradedFeedback()));
    }

    /**
     * Records that the sandbox cut a run short for its time or memory.
     * @param executionId the sandbox execution id
     */
    @Transactional
    public void recordCutShort(String executionId) {
        recordAnswer(executionId, BaselineOutcome.failed(CUT_SHORT));
    }

    /**
     * Records that the sandbox failed while running.
     * @param executionId the sandbox execution id
     */
    @Transactional
    public void recordSandboxFailure(String executionId) {
        recordAnswer(executionId, BaselineOutcome.failed(SANDBOX_FAILED));
    }

    private void recordAnswer(String executionId, BaselineOutcome outcome) {
        baselines.findBySandboxExecutionId(executionId).filter(BugFixBaselineEntity::isPending)
                .ifPresent(baseline -> {
                    baseline.complete(outcome, Instant.now());
                    log.info("Original-code run {} of challenge {} ended {}", baseline.getId(),
                            baseline.getChallengeId(), outcome.status());
                });
    }

    private BugFixBaselineEntity request(PracticalChallengeEntity challenge) {
        BugFixBaselineEntity baseline = baselines.save(BugFixBaselineEntity.pending(challenge.getId(),
                challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha(), Instant.now()));
        events.publishEvent(new BugFixBaselineRequested(baseline.getId().toString()));
        return baseline;
    }

    /**
     * Rebuilds what the runner needs from a pending baseline: the commits it was requested for and the language
     * and stack of the challenge, which decide how its original code is run.
     *
     * @param baselineId identifier of the stored baseline
     * @return the run, or null when the baseline or its challenge is gone or the baseline is no longer pending
     */
    private BaselineRun runOf(String baselineId) {
        BugFixBaselineEntity baseline = baselines.findById(UUID.fromString(baselineId)).orElse(null);
        if (baseline == null || !baseline.isPending()) {
            return null;
        }
        PracticalChallengeEntity challenge = challenges.findByIdWithType(baseline.getChallengeId()).orElse(null);
        if (challenge == null) {
            return null;
        }
        ProgrammingLanguage language = ProgrammingLanguage.fromStoredName(
                challenge.getChallengeType().getProfile().getLanguage().getName()).orElse(null);
        return BaselineRun.builder()
                .baselineId(baselineId)
                .challengeId(challenge.getId())
                .repositoryUrl(challenge.getRepositoryUrl())
                .courseId(challenge.getCourseId())
                .creatorId(challenge.getUserCreatorId())
                .language(language)
                .challengeStackId(challenge.getStackId())
                .templateCommitSha(baseline.getTemplateCommitSha())
                .testsCommitSha(baseline.getTestsCommitSha())
                .build();
    }

    private void record(String baselineId, BaselineHandoff handoff) {
        baselines.findById(UUID.fromString(baselineId)).filter(BugFixBaselineEntity::isPending)
                .ifPresent(baseline -> {
                    if (handoff.outcome() != null) {
                        baseline.complete(handoff.outcome(), Instant.now());
                    } else {
                        baseline.recordExecutionId(handoff.executionId());
                    }
                });
    }

    /**
     * Wires the staged organization guard without changing isolated unit construction.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires the web stack contract, which tells the challenges that need a composition from the ones that do not.
     * @param stacks the component stack dispatch
     */
    @Autowired(required = false)
    public void setComponentStacks(ComponentStackDispatch stacks) {
        this.componentStacks = stacks;
    }

    /**
     * Loads a bug-fixing challenge the caller may read. Reading the baseline is viewing.
     * @param challengeId the challenge id
     * @param callerId the caller id
     * @return the challenge
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     */
    private PracticalChallengeEntity visibleBugFixing(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        challengeAccess.requireView(challenge, callerId);
        return requireBugFixing(challenge);
    }

    /**
     * Loads a bug-fixing challenge the caller may edit. Running the original code is editing.
     * @param challengeId the challenge id
     * @param callerId the caller id
     * @return the challenge
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     * @throws ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException when the caller may only view it
     */
    private PracticalChallengeEntity editableBugFixing(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        return requireBugFixing(challenge);
    }

    private PracticalChallengeEntity loadChallenge(String challengeId) {
        return challenges.findByIdWithType(challengeId)
                .orElseThrow(() -> organizationAccess == null
                        ? new PracticalChallengeNotFoundException(challengeId)
                        : organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
    }

    private static PracticalChallengeEntity requireBugFixing(PracticalChallengeEntity challenge) {
        if (!BugFixGrading.isBugFixing(challenge)) {
            throw new BugFixBaselineException(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_NOT_BUG_FIXING_CHALLENGE,
                    "The challenge " + challenge.getId() + " is not a bug-fixing challenge");
        }
        return challenge;
    }

    private static boolean sameCommits(BugFixBaselineEntity baseline, PracticalChallengeEntity challenge) {
        return sameCommits(baseline, challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
    }

    private static boolean sameCommits(BugFixBaselineEntity baseline, String templateSha, String testsSha) {
        return Objects.equals(baseline.getTemplateCommitSha(), templateSha)
                && Objects.equals(baseline.getTestsCommitSha(), testsSha);
    }

    private static String notReadyDetail(String challengeId, BaselineStatus status) {
        if (status == null) {
            return "The original code of challenge " + challengeId + " was never run: save its template";
        }
        return switch (status) {
            case PENDING -> "The tests of challenge " + challengeId + " are still running against the original code";
            case INVALID -> "No test of challenge " + challengeId + " fails with the original code, so none"
                    + " detects the bug";
            default -> "The run of the original code of challenge " + challengeId + " failed: run it again";
        };
    }
}

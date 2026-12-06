package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import org.springframework.beans.factory.annotation.Autowired;

import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.InvalidRefactoringPolicyException;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicyParser;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringTemplateSources;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.workspace.application.BackendProjectRoot;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Owns the run of the hidden regression suite and the static analyzer against
 * the starter of a refactoring challenge: it requests one each time the
 * template is saved, hands it to the runner of the sandbox mode, records its
 * answer and tells whether attempts may start.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class RefactoringBaselineService {

    /** Organization ownership for professor-facing challenge operations. */
    private OrganizationAccess organizationAccess;

    /** Resolves the layout of the challenge language; absent in unit-built instances. */
    private ToolchainRegistry toolchains;

    /** Resolves the pinned rubric; absent in unit-built instances. */
    private EvaluationRubricService rubrics;

    /** Maximum records fetched per baseline sweep page. */
    private static final int DISPATCH_PAGE_SIZE = 100;

    /** Result of a successful claim update. */
    private static final int CLAIMED = 1;

    /** Minimum interval between reads of a lost sandbox result. */
    private static final Duration RECOVERY_RETRY_AGE = Duration.ofMinutes(5);

    /** Default maximum age of an unfinished run. */
    private static final int DEFAULT_MAX_RUN_MINUTES = 10;

    /** Reason of a run that no runner could take. */
    static final String NO_RUNNER = "No runner is configured for the sandbox mode";

    /** Reason of a run whose start failed unexpectedly. */
    static final String START_FAILED = "The run of the starter could not be started";

    /** Reason of an answer the sandbox could not grade. */
    static final String NOT_GRADED = "The sandbox could not grade the run of the starter";

    /** Reason of a run the sandbox failed. */
    public static final String SANDBOX_FAILED = "The sandbox failed while running the starter; run it again";

    /** Reason of a starter without deterministic metrics. */
    static final String NO_METRICS = "The refactoring analyzer is not available for the challenge language";

    /** Deadline after which an unfinished run must become retryable. */
    @Value("${app.refactoring.max-run-age:PT10M}")
    private Duration maxRunAge = Duration.ofMinutes(DEFAULT_MAX_RUN_MINUTES);

    /** Runs against the starter. */
    private final RefactoringBaselineRepository baselines;

    /** Challenges. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Runner of the sandbox mode, absent when the mode has none. */
    private final ObjectProvider<RefactoringBaselineRunner> runners;

    /** Reads the template at its pinned commits. */
    private final WorkspaceService workspace;

    /** Computes metrics and reads the policy. */
    private final RefactoringAnalyzer analyzer;

    /** Publishes the request, so the run starts once the request is committed. */
    private final ApplicationEventPublisher events;

    /** Short transactions of their own, used while no transaction is open. */
    private final TransactionTemplate ownTransaction;

    /**
     * Creates the service.
     * @param baselineRepository runs against the starter
     * @param challengeRepository challenges
     * @param runnerProvider runner of the sandbox mode
     * @param workspaceService template reader
     * @param refactoringAnalyzer metrics and policy reader
     * @param eventPublisher publishes the requests
     * @param transactionManager opens the short transactions
     * @param accessPolicy the access rule of the challenge
     */
    public RefactoringBaselineService(RefactoringBaselineRepository baselineRepository,
            PracticalChallengeJpaRepository challengeRepository, ObjectProvider<RefactoringBaselineRunner> runnerProvider,
            WorkspaceService workspaceService, RefactoringAnalyzer refactoringAnalyzer,
            ApplicationEventPublisher eventPublisher, PlatformTransactionManager transactionManager,
            ChallengeAccessPolicy accessPolicy) {
        this.baselines = baselineRepository;
        this.challenges = challengeRepository;
        this.challengeAccess = accessPolicy;
        this.runners = runnerProvider;
        this.workspace = workspaceService;
        this.analyzer = refactoringAnalyzer;
        this.events = eventPublisher;
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Wires the toolchains used to resolve the challenge layout.
     * @param toolchainRegistry the enabled toolchains
     */
    @Autowired(required = false)
    public void setToolchains(ToolchainRegistry toolchainRegistry) {
        this.toolchains = toolchainRegistry;
    }

    /**
     * Wires the rubric resolution used to match the correction style checks.
     * @param rubricService the rubric service
     */
    @Autowired(required = false)
    public void setRubrics(EvaluationRubricService rubricService) {
        this.rubrics = rubricService;
    }

    /**
     * Requests a run for the commits the template of a refactoring challenge
     * has now. Nothing is requested for another type, for a challenge without
     * a template or tests commit, or when the last run is for the same commits
     * and did not fail.
     * @param challengeId the challenge whose template was saved
     */
    public void requestFor(String challengeId) {
        PracticalChallengeEntity challenge = challenges.findByIdWithType(challengeId).orElse(null);
        if (challenge == null || !RefactoringGrading.isRefactoring(challenge)
                || challenge.getTestsVersionCommitSha() == null) {
            return;
        }
        String templateSha = certifiedTemplateSha(challenge);
        if (templateSha == null) {
            log.warn("The refactoring baseline of challenge {} was not requested: its template is not certified",
                    challengeId);
            return;
        }
        Optional<RefactoringBaselineEntity> last =
                baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                        challengeId, templateSha, challenge.getTestsVersionCommitSha());
        if (last.isPresent() && last.get().getStatus() != BaselineStatus.FAILED
                && styleChecksMatch(last.get(), challenge)) {
            return;
        }
        try {
            request(challenge, false);
        } catch (RuntimeException failure) {
            log.warn("The refactoring baseline of challenge {} could not be requested", challengeId, failure);
            try {
                failedRun(challenge, "The starter baseline could not be requested; run it again");
            } catch (RuntimeException nested) {
                log.warn("The failed refactoring baseline of challenge {} could not be stored", challengeId, nested);
            }
        }
    }

    /**
     * Requests a new run for the current commits of a challenge, whatever the
     * state of the last one. Only the creator of the challenge may ask.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the run requested, still pending
     */
    public RefactoringBaselineView rerun(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = editableRefactoring(challengeId, callerId);
        if (challenge.getVersionCommitSha() == null || challenge.getTestsVersionCommitSha() == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_TEMPLATE_NOT_SAVED,
                    "The template of challenge " + challengeId + " has not been saved yet");
        }
        if (certifiedTemplateSha(challenge) == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_TEMPLATE_NOT_SAVED,
                    "The template of challenge " + challengeId + " is not certified as sanitized");
        }
        return RefactoringBaselineView.of(request(challenge, true));
    }

    /**
     * The last run requested for a challenge. Only its creator may read it.
     * @param challengeId the challenge
     * @param callerId the calling professor
     * @return the run
     */
    @Transactional(readOnly = true)
    public RefactoringBaselineView latest(String challengeId, String callerId) {
        visibleRefactoring(challengeId, callerId);
        return baselines.findFirstByChallengeIdOrderByRequestedAtDesc(challengeId)
                .map(RefactoringBaselineView::of)
                .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.NOT_FOUND,
                        PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_FOUND,
                        "No baseline was requested for challenge " + challengeId));
    }

    /**
     * Requires a ready baseline for the current template and tests commits.
     * @param challenge the challenge of the attempt
     * @return the ready run, or null for another challenge type
     */
    @Transactional(readOnly = true)
    public RefactoringBaselineView requireReady(PracticalChallengeEntity challenge) {
        return requireReadyFor(challenge, challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
    }

    /**
     * Requires a ready baseline for the given template and tests commits: those of the publication revision the
     * attempt is built from, which may be older than the current ones while the professor edits a published
     * challenge. For the current commits it matches the starter hash as {@link #requireReady} does; for older ones
     * it matches the template commit, the only identity a past revision keeps.
     * @param challenge the challenge of the attempt
     * @param templateSha the template commit the attempt is built from
     * @param testsSha the tests commit the attempt is graded with
     * @return the ready run, or null for another challenge type
     */
    @Transactional(readOnly = true)
    public RefactoringBaselineView requireReadyFor(PracticalChallengeEntity challenge, String templateSha,
            String testsSha) {
        if (!RefactoringGrading.isRefactoring(challenge)) {
            return null;
        }
        Optional<RefactoringBaselineEntity> latest = latestFor(challenge, templateSha, testsSha);
        boolean ready = latest.isPresent() && latest.get().getStatus() == BaselineStatus.READY;
        boolean rubricChanged = ready && !styleChecksMatch(latest.get(), challenge);
        if (ready && !rubricChanged) {
            return RefactoringBaselineView.of(latest.get());
        }
        BaselineStatus status = latest.map(RefactoringBaselineEntity::getStatus).orElse(null);
        throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                notReadyDetail(challenge.getId(), status, rubricChanged));
    }

    /**
     * Tells whether a refactoring challenge has a ready run for its current template and tests
     * commits, the same rule {@link #requireReady} enforces, without throwing. Any other type passes.
     * @param challenge the challenge, with its catalog row
     * @return {@code true} when an attempt may start, {@code false} when no run for the current commits is ready
     */
    @Transactional(readOnly = true)
    public boolean isReady(PracticalChallengeEntity challenge) {
        return !RefactoringGrading.isRefactoring(challenge)
                || latestFor(challenge).filter(run -> run.getStatus() == BaselineStatus.READY).isPresent();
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

    private Optional<RefactoringBaselineEntity> latestFor(PracticalChallengeEntity challenge) {
        return latestFor(challenge, challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
    }

    private Optional<RefactoringBaselineEntity> latestFor(PracticalChallengeEntity challenge, String template,
            String tests) {
        if (tests == null) {
            return Optional.empty();
        }
        boolean current = Objects.equals(template, challenge.getVersionCommitSha())
                && Objects.equals(tests, challenge.getTestsVersionCommitSha());
        String sourceHash = current ? challenge.getRefactoringSourceHash() : null;
        if (sourceHash != null) {
            return baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                    challenge.getId(), sourceHash, tests);
        }
        return template == null ? Optional.empty()
                : baselines.findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaOrderByRequestedAtDesc(
                        challenge.getId(), template, tests);
    }

    /**
     * Starts a requested run: reads what it needs in a short transaction, hands
     * it to the runner with no transaction open and records what the start gave
     * back in another short transaction.
     * @param baselineId the run
     */
    public void dispatch(String baselineId) {
        Instant now = Instant.now();
        BaselineRun stored = ownTransaction.execute(status -> runOf(baselineId));
        if (stored == null) {
            return;
        }
        // The composition is read from the commits the row already stored, outside the transaction, so a web
        // challenge travels with its component stacks and a restart derives them again.
        var composition = TemplateComposition.read(workspace, stored.getChallengeId(),
                stored.getTemplateCommitSha(), stored.getTestsCommitSha()).orElse(null);
        // A legacy stack row may predate components_layout and still keep its project under components/api.
        // The composition resolves the stacks when it exists; without one, the tree decides the layout.
        boolean componentsLayout = stored.isComponentsLayout()
                || (composition == null && componentsLayoutFromTree(stored));
        BaselineRun run = stored.toBuilder().composition(composition)
                .componentsLayout(componentsLayout).build();
        if (claimDispatch(baselineId, now) == null) {
            return;
        }
        BaselineHandoff finalHandoff = startRun(run, baselineId);
        ownTransaction.executeWithoutResult(status -> baselines.findById(UUID.fromString(baselineId))
                .filter(RefactoringBaselineEntity::isPending)
                .ifPresent(baseline -> {
                    if (finalHandoff.outcome() != null) {
                        baseline.complete(finalHandoff.outcome(), Instant.now());
                    } else {
                        baseline.recordExecutionId(finalHandoff.executionId());
                    }
                }));
    }

    private RefactoringBaselineEntity claimDispatch(String baselineId, Instant now) {
        return ownTransaction.execute(status -> {
            RefactoringBaselineEntity current = baselines.findById(UUID.fromString(baselineId))
                    .filter(value -> value.getStatus() == BaselineStatus.PENDING
                            && value.getSandboxExecutionId() == null)
                    .orElse(null);
            if (current == null
                    || baselines.claimDispatch(current.getId(), BaselineStatus.PENDING, now) != 1) {
                return null;
            }
            return current;
        });
    }

    private BaselineHandoff startRun(BaselineRun run, String baselineId) {
        BaselineHandoff handoff;
        try {
            RefactoringBaselineRunner runner = runners.getIfAvailable();
            handoff = runner == null ? BaselineHandoff.ended(BaselineOutcome.failed(NO_RUNNER))
                    : runner.start(run);
        } catch (RuntimeException failure) {
            log.warn("The starter run {} of challenge {} could not be started", baselineId, run.getChallengeId(), failure);
            handoff = BaselineHandoff.ended(BaselineOutcome.failed(START_FAILED));
        }
        return handoff == null ? BaselineHandoff.ended(BaselineOutcome.failed(START_FAILED)) : handoff;
    }

    /**
     * Records a sandbox answer identified by the refactoring correlation prefix.
     * @param attemptId the correlation key
     * @param result the sandbox answer
     * @return whether a pending run accepted it
     */
    @Transactional
    public boolean recordSandboxAnswerByCorrelation(String attemptId, RunnerResult result) {
        return recordSandboxAnswerByCorrelation(attemptId, null, result);
    }

    /**
     * Records a sandbox answer identified by the refactoring correlation only
     * when the execution it names belongs to that run.
     * @param attemptId the correlation key
     * @param executionId the sandbox execution id, or null when it is unknown
     * @param result the sandbox answer
     * @return whether a pending run accepted it
     */
    @Transactional
    public boolean recordSandboxAnswerByCorrelation(String attemptId, String executionId, RunnerResult result) {
        if (attemptId == null || !attemptId.startsWith(RefactoringBaselineRunner.CORRELATION_PREFIX)) {
            return false;
        }
        try {
            UUID baselineId = UUID.fromString(
                    attemptId.substring(RefactoringBaselineRunner.CORRELATION_PREFIX.length()));
            return baselines.findById(baselineId)
                    .filter(RefactoringBaselineEntity::isPending)
                    .filter(baseline -> executionId == null || baseline.getSandboxExecutionId() == null
                            || executionId.equals(baseline.getSandboxExecutionId()))
                    .map(baseline -> record(baselineId, result))
                    .orElse(false);
        } catch (IllegalArgumentException invalidId) {
            log.warn("Invalid refactoring baseline correlation {}", attemptId);
            return false;
        }
    }

    /**
     * Records a sandbox answer identified by its execution id.
     * @param executionId the sandbox execution id
     * @param result the sandbox answer
     * @return whether a pending run accepted it
     */
    @Transactional
    public boolean recordSandboxAnswer(String executionId, RunnerResult result) {
        return baselines.findBySandboxExecutionId(executionId)
                .filter(RefactoringBaselineEntity::isPending)
                .map(baseline -> record(baseline.getId(), result))
                .orElse(false);
    }

    /**
     * Records a run that the sandbox could not grade.
     * @param baselineId the run
     * @param reason why
     * @return whether a pending run accepted the failure
     */
    @Transactional
    public boolean recordFailure(String baselineId, String reason) {
        return recordFailure(baselineId, null, reason);
    }

    /**
     * Records a run that the sandbox could not grade, only when the execution
     * it names belongs to that run.
     * @param baselineId the run
     * @param executionId the sandbox execution id, or null when it is unknown
     * @param reason why
     * @return whether a pending run accepted the failure
     */
    @Transactional
    public boolean recordFailure(String baselineId, String executionId, String reason) {
        if (baselineId == null || baselineId.isBlank()) {
            return false;
        }
        try {
            return baselines.findById(UUID.fromString(baselineId))
                    .filter(RefactoringBaselineEntity::isPending)
                    .filter(baseline -> executionId == null || baseline.getSandboxExecutionId() == null
                            || executionId.equals(baseline.getSandboxExecutionId()))
                    .map(baseline -> {
                        baseline.complete(BaselineOutcome.failed(reason), Instant.now());
                        return true;
                    })
                    .orElse(false);
        } catch (IllegalArgumentException invalidId) {
            log.warn("Invalid refactoring baseline id {}", baselineId);
            return false;
        }
    }

    /**
     * Records a failure on the run the sandbox knows by its execution id.
     * @param executionId the sandbox execution id
     * @param reason why the run is not usable
     */
    @Transactional
    public void recordFailureByExecutionId(String executionId, String reason) {
        if (executionId == null || executionId.isBlank()) {
            return;
        }
        baselines.findBySandboxExecutionId(executionId).filter(RefactoringBaselineEntity::isPending)
                .ifPresent(baseline -> baseline.complete(BaselineOutcome.failed(reason), Instant.now()));
    }

    /**
     * Whether a sandbox execution still belongs to a pending run.
     * @param executionId the sandbox execution id
     * @return true while pending
     */
    @Transactional(readOnly = true)
    public boolean isAwaiting(String executionId) {
        return executionId != null && baselines.findBySandboxExecutionId(executionId)
                .filter(RefactoringBaselineEntity::isPending).isPresent();
    }

    /**
     * Expires unconfirmed dispatches and requests recovery of lost results.
     * Every row is closed in its own short transaction, so a stale optimistic
     * lease or a failed recovery cannot abort the rest of the sweep.
     */
    @SuppressWarnings("PMD.CognitiveComplexity")
    @Scheduled(fixedDelayString = "${app.refactoring.sweep-ms:60000}")
    public void sweep() {
        Instant now = Instant.now();
        Instant expiryCutoff = now.minus(maxRunAge);
        Instant recoveryCutoff = now.minus(RECOVERY_RETRY_AGE);

        List<RefactoringBaselineEntity> unconfirmed = new ArrayList<>();
        for (int page = 0; ; page++) {
            List<RefactoringBaselineEntity> batch = baselines
                    .findAllByStatusAndSandboxExecutionIdIsNullAndRequestedAtBefore(
                            BaselineStatus.PENDING, expiryCutoff, PageRequest.of(page, DISPATCH_PAGE_SIZE));
            unconfirmed.addAll(batch);
            if (batch.size() < DISPATCH_PAGE_SIZE) {
                break;
            }
        }
        for (RefactoringBaselineEntity baseline : unconfirmed) {
            try {
                expire(baseline);
            } catch (RuntimeException failure) {
                log.warn("The refactoring baseline {} could not be expired", baseline.getId(), failure);
            }
        }

        List<RefactoringBaselineEntity> inFlight = new ArrayList<>();
        for (int page = 0; ; page++) {
            List<RefactoringBaselineEntity> batch = baselines.findAllByStatusAndSandboxExecutionIdIsNotNull(
                    BaselineStatus.PENDING, PageRequest.of(page, DISPATCH_PAGE_SIZE));
            inFlight.addAll(batch);
            if (batch.size() < DISPATCH_PAGE_SIZE) {
                break;
            }
        }
        for (RefactoringBaselineEntity baseline : inFlight) {
            try {
                if (baseline.getRequestedAt().isBefore(recoveryCutoff)
                        && (baseline.getRecoveryRequestedAt() == null
                        || baseline.getRecoveryRequestedAt().isBefore(recoveryCutoff))
                        && baselines.claimRecovery(baseline.getId(), BaselineStatus.PENDING,
                                recoveryCutoff, now) == CLAIMED) {
                    recover(baseline);
                }
                expire(baseline);
            } catch (RuntimeException failure) {
                log.warn("The refactoring baseline {} could not be swept", baseline.getId(), failure);
            }
        }
    }

    private void recover(RefactoringBaselineEntity baseline) {
        try {
            events.publishEvent(new RefactoringBaselineRecoveryRequested(baseline.getId().toString(),
                    baseline.getSandboxExecutionId()));
        } catch (RuntimeException failure) {
            log.warn("Could not recover refactoring baseline {}", baseline.getId(), failure);
        }
    }

    private void expire(RefactoringBaselineEntity baseline) {
        if (!baseline.isPending() || !baseline.getRequestedAt().plus(maxRunAge).isBefore(Instant.now())) {
            return;
        }
        ownTransaction.executeWithoutResult(status -> baselines.findById(baseline.getId())
                .filter(RefactoringBaselineEntity::isPending)
                .ifPresent(current -> current.complete(BaselineOutcome.failed(BaselineOutcome.CUT_SHORT),
                        Instant.now())));
    }

    private RefactoringBaselineEntity request(PracticalChallengeEntity challenge, boolean force) {
        String templateSha = requireCertifiedTemplateSha(challenge);
        InlineTemplateSnapshot snapshot;
        try {
            snapshot = workspace.readInlineTemplate(challenge.getId(),
                    templateSha, challenge.getTestsVersionCommitSha());
            List<String> missing = workspace.missingContentAt(challenge, templateSha,
                    challenge.getTestsVersionCommitSha());
            if (!missing.isEmpty()) {
                return invalidRun(challenge, "The template is incomplete: " + String.join(", ", missing));
            }
        } catch (RuntimeException failure) {
            log.warn("The template of challenge {} could not be read for its baseline", challenge.getId(), failure);
            return failedRun(challenge, "The template could not be read; run the starter again");
        }
        ProgrammingLanguage language = languageOf(challenge);
        ProjectLayout layout = layoutOf(language);
        String sourceHash = RefactoringSourceSet.sourceHash(layout, snapshot.mainFiles());
        List<WorkspaceFile> sources = new ArrayList<>(snapshot.hiddenFiles());
        sources.addAll(snapshot.mainFiles());
        String backendRoot = BackendProjectRoot.resolve(challenge.getStackId(), challenge.isComponentsLayout(),
                sources, "");
        // Only the tests branch counts: grading adds its pinned tests, while a test on main reaches the student.
        // Checked before reuse, so a baseline accepted under a looser rule is not handed out again.
        if (!RefactoringTemplateSources.hasPrivateRegressionTest(layout, backendRoot, snapshot.hiddenFiles())) {
            return invalidRun(challenge, BaselineOutcome.NO_TESTS);
        }
        if (!force) {
            Optional<RefactoringBaselineEntity> reusable =
                    baselines.findFirstByChallengeIdAndSourceHashAndTestsCommitShaOrderByRequestedAtDesc(
                            challenge.getId(), sourceHash, challenge.getTestsVersionCommitSha());
            if (reusable.isPresent() && reusable.get().getStatus() != BaselineStatus.FAILED
                    && styleChecksMatch(reusable.get(), challenge)) {
                recordChallengeHash(challenge, sourceHash);
                return reusable.get();
            }
        }
        Optional<String> manifest = analyzer.policyManifest(sources);
        if (manifest.isEmpty()) {
            return invalidRun(challenge, BaselineOutcome.NO_POLICY);
        }
        try {
            RefactoringPolicyParser.parse(manifest.get());
        } catch (InvalidRefactoringPolicyException invalid) {
            return invalidRun(challenge, BaselineOutcome.NO_POLICY);
        }
        Set<StyleCheck> styleChecks = styleChecksOf(challenge);
        Optional<RefactoringMetrics> metrics = analyzer.metrics(language, layout, styleChecks,
                snapshot.mainFiles());
        if (metrics.isEmpty()) {
            return invalidRun(challenge, NO_METRICS);
        }
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(challenge.getId(),
                templateSha, challenge.getTestsVersionCommitSha(), Instant.now());
        baseline.recordPolicy(sha256(manifest.get()), manifest.get());
        baseline.recordMetrics(metrics.get());
        baseline.recordLanguage(language.name());
        baseline.recordStyleChecks(styleChecks);
        baseline.recordSourceHash(sourceHash);
        String storedChecks = StyleCheck.toStored(styleChecks);
        try {
            return ownTransaction.execute(status -> {
                RefactoringBaselineEntity saved = baselines.save(baseline);
                challenges.recordRefactoringSourceHashIfCurrent(challenge.getId(), sourceHash,
                        challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
                events.publishEvent(new RefactoringBaselineRequested(saved.getId().toString()));
                return saved;
            });
        } catch (RuntimeException failure) {
            if (isUniqueViolation(failure)) {
                RefactoringBaselineEntity reused = baselines
                        .findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                                challenge.getId(), sourceHash, challenge.getTestsVersionCommitSha(), storedChecks,
                                BaselineStatus.PENDING)
                        .or(() -> baselines
                                .findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksOrderByRequestedAtDesc(
                                        challenge.getId(), sourceHash,
                                        challenge.getTestsVersionCommitSha(), storedChecks))
                        .orElseThrow(() -> failure);
                recordChallengeHash(challenge, sourceHash);
                return reused;
            }
            throw failure;
        }
    }

    private void recordChallengeHash(PracticalChallengeEntity challenge, String sourceHash) {
        ownTransaction.executeWithoutResult(status -> challenges.recordRefactoringSourceHashIfCurrent(
                challenge.getId(), sourceHash, challenge.getVersionCommitSha(),
                challenge.getTestsVersionCommitSha()));
    }

    private static boolean isUniqueViolation(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof org.springframework.dao.DataIntegrityViolationException
                    || current instanceof org.hibernate.exception.ConstraintViolationException
                    || current instanceof java.sql.SQLIntegrityConstraintViolationException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private RefactoringBaselineEntity invalidRun(PracticalChallengeEntity challenge, String reason) {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(challenge.getId(),
                challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha(), Instant.now());
        baseline.complete(BaselineOutcome.invalid(reason), Instant.now());
        return ownTransaction.execute(status -> {
            challenges.recordRefactoringSourceHashIfCurrent(challenge.getId(), null,
                    challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
            return baselines.save(baseline);
        });
    }

    private RefactoringBaselineEntity failedRun(PracticalChallengeEntity challenge, String reason) {
        RefactoringBaselineEntity baseline = RefactoringBaselineEntity.pending(challenge.getId(),
                challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha(), Instant.now());
        baseline.complete(BaselineOutcome.failed(reason), Instant.now());
        return ownTransaction.execute(status -> {
            challenges.recordRefactoringSourceHashIfCurrent(challenge.getId(), null,
                    challenge.getVersionCommitSha(), challenge.getTestsVersionCommitSha());
            return baselines.save(baseline);
        });
    }

    /**
     * Resolves whether a legacy stack row keeps its project under the backend component root. The
     * composition is preferred; this is only the tree fallback for rows provisioned before the layout flag existed.
     * @param run the run being dispatched
     * @return true when the template tree lives under components/api
     */
    private boolean componentsLayoutFromTree(BaselineRun run) {
        if (workspace == null || run.getChallengeStackId() == null || run.getChallengeStackId().isBlank()) {
            return false;
        }
        try {
            InlineTemplateSnapshot snapshot = workspace.readInlineTemplate(run.getChallengeId(),
                    run.getTemplateCommitSha(), run.getTestsCommitSha());
            return snapshot != null && !BackendProjectRoot.resolve(run.getChallengeStackId(), false,
                    snapshot.mainFiles(), "").isBlank();
        } catch (RuntimeException failure) {
            log.warn("Could not resolve the components layout of baseline {}: {}",
                    run.getBaselineId(), failure.getMessage());
            return false;
        }
    }

    private BaselineRun runOf(String baselineId) {
        return baselines.findById(UUID.fromString(baselineId))
                .filter(baseline -> baseline.getStatus() == BaselineStatus.PENDING)
                .flatMap(baseline -> challenges.findByIdWithType(baseline.getChallengeId()).map(challenge ->
                        BaselineRun.builder()
                                .baselineId(baseline.getId().toString())
                                .challengeId(challenge.getId())
                                .repositoryUrl(challenge.getRepositoryUrl())
                                .courseId(challenge.getCourseId())
                                .creatorId(challenge.getUserCreatorId())
                                .language(languageOf(challenge))
                                .challengeStackId(challenge.getStackId())
                                .componentsLayout(challenge.isComponentsLayout())
                                .templateCommitSha(baseline.getTemplateCommitSha())
                                .testsCommitSha(baseline.getTestsCommitSha())
                                .styleChecks(storedStyleChecks(baseline.getStyleChecks()))
                                .build()))
                .orElse(null);
    }

    private boolean record(UUID baselineId, RunnerResult result) {
        return baselines.findById(baselineId).filter(RefactoringBaselineEntity::isPending).map(baseline -> {
            RefactoringMetrics metrics = baseline.metrics();
            baseline.complete(BaselineOutcome.of(result, metrics), Instant.now());
            return true;
        }).orElse(false);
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
     * Loads a refactoring challenge the caller may read. Reading the baseline is viewing.
     * @param challengeId the challenge id
     * @param callerId the caller id
     * @return the challenge
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     */
    private PracticalChallengeEntity visibleRefactoring(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        challengeAccess.requireView(challenge, callerId);
        return requireRefactoring(challenge);
    }

    /**
     * Loads a refactoring challenge the caller may edit. Running the starter is editing.
     * @param challengeId the challenge id
     * @param callerId the caller id
     * @return the challenge
     * @throws PracticalChallengeNotFoundException when the caller may not see the challenge
     * @throws ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException when the caller may only view it
     */
    private PracticalChallengeEntity editableRefactoring(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        return requireRefactoring(challenge);
    }

    private PracticalChallengeEntity loadChallenge(String challengeId) {
        return challenges.findByIdWithType(challengeId)
                .orElseThrow(() -> organizationAccess == null
                        ? new PracticalChallengeNotFoundException(challengeId)
                        : organizationAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
    }

    private static PracticalChallengeEntity requireRefactoring(PracticalChallengeEntity challenge) {
        if (!RefactoringGrading.isRefactoring(challenge)) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_NOT_REFACTORING_CHALLENGE,
                    "Challenge " + challenge.getId() + " is not a refactoring challenge");
        }
        return challenge;
    }

    private static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }

    private static ProgrammingLanguage languageOf(PracticalChallengeEntity challenge) {
        if (challenge.getChallengeType() == null || challenge.getChallengeType().getProfile() == null
                || challenge.getChallengeType().getProfile().getLanguage() == null) {
            return ProgrammingLanguage.JAVA;
        }
        return ProgrammingLanguage.fromStoredName(
                challenge.getChallengeType().getProfile().getLanguage().getName()).orElse(null);
    }

    private ProjectLayout layoutOf(ProgrammingLanguage language) {
        if (language == null) {
            throw new IllegalStateException("The challenge carries no language");
        }
        return toolchains == null ? JavaProjectLayout.INSTANCE : toolchains.layoutOf(language.templateLanguage());
    }

    private Set<StyleCheck> styleChecksOf(PracticalChallengeEntity challenge) {
        return rubrics == null ? StyleCheck.defaults() : rubrics.engineProfileOf(challenge).getStyleChecks();
    }

    private static Set<StyleCheck> storedStyleChecks(String stored) {
        return stored == null || stored.isBlank() ? StyleCheck.defaults() : StyleCheck.fromStored(stored);
    }

    private static String requireCertifiedTemplateSha(PracticalChallengeEntity challenge) {
        String templateSha = certifiedTemplateSha(challenge);
        if (templateSha == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_TEMPLATE_NOT_SAVED,
                    "The template of challenge " + challenge.getId() + " is not certified as sanitized");
        }
        return templateSha;
    }

    private static String certifiedTemplateSha(PracticalChallengeEntity challenge) {
        String sanitized = challenge.getSanitizedTemplateCommitSha();
        return sanitized == null || sanitized.isBlank() ? challenge.getVersionCommitSha() : sanitized;
    }

    private boolean styleChecksMatch(RefactoringBaselineEntity baseline, PracticalChallengeEntity challenge) {
        // Rows written before V116 have no style_checks; they keep the old permissive behaviour.
        String stored = baseline.getStyleChecks();
        return stored == null || stored.isBlank()
                || StyleCheck.fromStored(stored).equals(styleChecksOf(challenge));
    }

    private static String notReadyDetail(String challengeId, BaselineStatus status, boolean rubricChanged) {
        if (rubricChanged) {
            return "The rubric of challenge " + challengeId + " changed; validate the starter again";
        }
        if (status == null) {
            return "No baseline exists for the current template and tests commits of challenge " + challengeId;
        }
        return "The latest baseline of challenge " + challengeId + " is " + status;
    }
}

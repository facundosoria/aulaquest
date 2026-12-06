package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import org.springframework.beans.factory.annotation.Autowired;

import ar.edu.utn.frc.tup.p4.dtos.validation.SafeRelativePathValidator;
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
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringComparison;
import ar.edu.utn.frc.tup.p4.refactoring.domain.InvalidRefactoringPolicyException;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringDraftSnapshot;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringMetrics;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicy;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringPolicyParser;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewEntity;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringPreviewRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.EvaluationRubricService;
import ar.edu.utn.frc.tup.p4.workspace.application.BackendProjectRoot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Owns retained preview inputs, execution handoff and bounded recovery. */
@Service
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class RefactoringPreviewService {

    /** Organization ownership for professor-facing challenge operations. */
    private OrganizationAccess organizationAccess;

    /** Resolves the layout of the challenge language; absent in unit-built instances. */
    private ToolchainRegistry toolchains;

    /** Resolves the pinned rubric; absent in unit-built instances. */
    private EvaluationRubricService rubrics;

    /** Reads the pinned template content; absent in unit-built instances. */
    private WorkspaceService workspace;

    /** Maximum age of any preview, in seconds. */
    private static final int MAX_RUN_SECONDS = 300;

    /** Minimum interval between reads of a lost preview result. */
    private static final Duration RECOVERY_RETRY_AGE = Duration.ofMinutes(1);

    /** Maximum number of expired previews closed per sweep run. */
    private static final int EXPIRY_BATCH_SIZE = 100;

    /** The project's relative-path rule, also enforced on the web request. */
    private static final SafeRelativePathValidator SAFE_PATHS = new SafeRelativePathValidator();

    /** Maximum number of source files retained in a preview. */
    private static final int MAX_FILES = 100;

    /** Maximum UTF-8 bytes retained in a preview. */
    private static final int MAX_SOURCE_BYTES = 512 * 1024;

    /** Persistent editor preview runs. */
    private final RefactoringPreviewRepository previews;

    /** Challenge metadata. */
    private final PracticalChallengeJpaRepository challenges;

    /** Who may see and who may edit the challenge. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Runner selected by the configured sandbox mode. */
    private final ObjectProvider<RefactoringPreviewRunner> runners;

    /** Publishes committed preview requests. */
    private final ApplicationEventPublisher events;

    /** Serializes retained editor source files. */
    private final ObjectMapper mapper;

    /** Computes draft metrics. */
    private final RefactoringAnalyzer analyzer;

    /** Reads the frozen baseline for the comparison. */
    private RefactoringBaselineRepository baselines;

    /** Short independent transactions around runner I/O. */
    private final TransactionTemplate ownTransaction;

    /**
     * Creates the preview component.
     * @param previewRepository persistent editor preview runs
     * @param challengeRepository challenge metadata and ownership
     * @param runnerProvider runner selected by the sandbox mode
     * @param eventPublisher publishes committed preview requests
     * @param objectMapper serializes retained editor source files
     * @param refactoringAnalyzer computes draft metrics
     * @param transactionManager opens short independent transactions
     * @param accessPolicy the access rule of the challenge
     */
    public RefactoringPreviewService(RefactoringPreviewRepository previewRepository,
            PracticalChallengeJpaRepository challengeRepository, ObjectProvider<RefactoringPreviewRunner> runnerProvider,
            ApplicationEventPublisher eventPublisher, ObjectMapper objectMapper, RefactoringAnalyzer refactoringAnalyzer,
            PlatformTransactionManager transactionManager, ChallengeAccessPolicy accessPolicy) {
        this.previews = previewRepository;
        this.challenges = challengeRepository;
        this.challengeAccess = accessPolicy;
        this.runners = runnerProvider;
        this.events = eventPublisher;
        this.mapper = objectMapper;
        this.analyzer = refactoringAnalyzer;
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Wires the baseline lookup used by the preview comparison.
     * @param baselineRepository frozen baselines
     */
    @Autowired(required = false)
    public void setBaselines(RefactoringBaselineRepository baselineRepository) {
        this.baselines = baselineRepository;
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
     * Wires the reader used to validate the saved template at its pinned commits.
     * @param workspaceService the workspace reader
     */
    @Autowired(required = false)
    public void setWorkspace(WorkspaceService workspaceService) {
        this.workspace = workspaceService;
    }

    /**
     * Retains an authorized editor snapshot and schedules its execution.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param files non-test source files of the editor snapshot
     * @return the request result
     */
    @Transactional
    public RefactoringPreviewView request(String challengeId, String callerId, List<WorkspaceFile> files) {
        return request(challengeId, callerId, files, PreviewTestSource.SAVED);
    }

    /**
     * Retains an authorized editor snapshot and schedules its execution.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param files editor files: non-test sources for SAVED, the complete draft for DRAFT
     * @param testSource where the executed tests come from; SAVED when null
     * @return the request result
     */
    @Transactional
    public RefactoringPreviewView request(String challengeId, String callerId, List<WorkspaceFile> files,
            PreviewTestSource testSource) {
        PracticalChallengeEntity challenge = editableRefactoring(challengeId, callerId);
        ProgrammingLanguage language = languageOf(challenge);
        ProjectLayout layout = layoutOf(language);
        String backendRoot = BackendProjectRoot.resolve(challenge.getStackId(), challenge.isComponentsLayout(),
                files, "");
        PreviewTestSource source = testSource == null ? PreviewTestSource.SAVED : testSource;
        String draftPolicy = null;
        if (source == PreviewTestSource.DRAFT) {
            draftPolicy = validateDraft(layout, backendRoot, files).policy();
        } else {
            validate(layout, files);
            requireSavedContent(challenge);
        }
        if (!isPresent(challenge.getRepositoryUrl()) || !isPresent(challenge.getVersionCommitSha())
                || !isPresent(challenge.getTestsVersionCommitSha())) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "Save the template before requesting an editor preview");
        }
        String serialized;
        try {
            serialized = mapper.writeValueAsString(files);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not retain the editor draft", failure);
        }
        Set<StyleCheck> styleChecks = styleChecksOf(challenge);
        RefactoringPreviewRun run = RefactoringPreviewRun.builder().challengeId(challengeId)
                .repositoryUrl(challenge.getRepositoryUrl()).courseId(challenge.getCourseId())
                .courseCohortId(challenge.getCourseCohortId()).creatorId(challenge.getUserCreatorId())
                .language(language).challengeStackId(challenge.getStackId())
                .componentsLayout(!backendRoot.isBlank()).backendRoot(backendRoot)
                .templateCommitSha(challenge.getVersionCommitSha())
                .testsCommitSha(challenge.getTestsVersionCommitSha()).testSource(source)
                .draftPolicy(draftPolicy).build();
        RefactoringPreviewEntity preview = previews.save(RefactoringPreviewEntity.pending(run, serialized,
                challenge.getRefactoringSourceHash(), StyleCheck.toStored(styleChecks), Instant.now()));
        preview.recordMetrics(analyzer.metrics(language, layout, styleChecks, files).orElse(null));
        events.publishEvent(new RefactoringPreviewRequested(preview.getId().toString()));
        return withComparison(RefactoringPreviewView.of(preview), preview);
    }

    /**
     * Returns one preview.
     * @param challengeId challenge being authored
     * @param previewId stable preview identifier
     * @param callerId authenticated teacher identifier
     * @return the preview
     */
    @Transactional(readOnly = true)
    public RefactoringPreviewView get(String challengeId, String previewId, String callerId) {
        visibleRefactoring(challengeId, callerId);
        try {
            return previews.findByIdAndChallengeId(UUID.fromString(previewId), challengeId)
                    .map(preview -> withComparison(RefactoringPreviewView.of(preview), preview))
                    .orElseThrow(() -> new RefactoringBaselineException(HttpStatus.NOT_FOUND,
                            PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_NOT_FOUND, "Preview was not found"));
        } catch (IllegalArgumentException invalidId) {
            RefactoringBaselineException failure = new RefactoringBaselineException(HttpStatus.NOT_FOUND,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_NOT_FOUND, "Preview was not found");
            failure.initCause(invalidId);
            throw failure;
        }
    }

    /**
     * Hands retained inputs to the configured runner outside the database transaction.
     * @param previewId stable preview identifier
     */
    public void dispatch(String previewId) {
        boolean claimed = ownTransaction.execute(status -> previews.claimDispatch(
                UUID.fromString(previewId), BaselineStatus.PENDING, Instant.now()) == 1);
        if (!claimed) {
            return;
        }
        RefactoringPreviewRun stored = ownTransaction.execute(status -> runOf(previewId));
        if (stored == null) {
            ownTransaction.executeWithoutResult(status -> previews.findById(UUID.fromString(previewId))
                    .filter(RefactoringPreviewEntity::isPending).ifPresent(preview -> preview.complete(
                            BaselineOutcome.failed("The editor draft could not be loaded; run the preview again"),
                            Instant.now())));
            return;
        }
        // The composition is read from the commits the row already stored, outside the transaction, so a preview
        // redispatched after a restart sends the same stacks a first grade would.
        RefactoringPreviewRun run = stored.toBuilder().composition(TemplateComposition.read(workspace,
                stored.getChallengeId(), stored.getTemplateCommitSha(), stored.getTestsCommitSha()).orElse(null))
                .build();
        final AtomicReference<RefactoringPreviewHandoff> handoff = new AtomicReference<>();
        try {
            RefactoringPreviewRunner runner = runners.getIfAvailable();
            handoff.set(runner == null
                    ? RefactoringPreviewHandoff.ended(BaselineOutcome.failed("No preview runner is configured"))
                    : runner.start(run));
        } catch (RuntimeException failure) {
            log.warn("Could not dispatch refactoring preview {}", previewId, failure);
            handoff.set(RefactoringPreviewHandoff.ended(BaselineOutcome.failed("The preview could not be started")));
        }
        RefactoringPreviewHandoff result = handoff.get();
        if (result == null) {
            result = RefactoringPreviewHandoff.ended(BaselineOutcome.failed("The preview runner returned no result"));
        }
        RefactoringPreviewHandoff finalResult = result;
        ownTransaction.executeWithoutResult(status -> previews.findById(UUID.fromString(previewId))
                .filter(RefactoringPreviewEntity::isPending).ifPresent(preview -> record(preview, finalResult)));
    }

    /**
     * Whether an execution still belongs to a pending preview.
     * @param executionId sandbox execution identifier
     * @return whether the preview is still pending
     */
    @Transactional(readOnly = true)
    public boolean isAwaiting(String executionId) {
        return executionId != null && previews.findBySandboxExecutionId(executionId)
                .map(RefactoringPreviewEntity::isPending).orElse(false);
    }

    /**
     * Records a sandbox answer identified by the preview correlation.
     * @param correlationId configured correlation id
     * @param result sandbox answer
     * @return whether a pending preview accepted it
     */
    @Transactional
    public boolean recordSandboxAnswerByCorrelation(String correlationId, RunnerResult result) {
        return recordSandboxAnswerByCorrelation(correlationId, null, result);
    }

    /**
     * Records a sandbox answer identified by the preview correlation only when
     * the execution it names belongs to that preview.
     * @param correlationId configured correlation id
     * @param executionId sandbox execution id, or null when it is unknown
     * @param result sandbox answer
     * @return whether a pending preview accepted it
     */
    @Transactional
    public boolean recordSandboxAnswerByCorrelation(String correlationId, String executionId, RunnerResult result) {
        if (correlationId == null || !correlationId.startsWith(RefactoringPreviewRunner.CORRELATION_PREFIX)) {
            return false;
        }
        try {
            RefactoringPreviewEntity preview = previews.findById(UUID.fromString(
                    correlationId.substring(RefactoringPreviewRunner.CORRELATION_PREFIX.length()))).orElse(null);
            if (preview == null || !preview.isPending()
                    || executionId != null && preview.getSandboxExecutionId() != null
                    && !executionId.equals(preview.getSandboxExecutionId())) {
                return false;
            }
            preview.complete(BaselineOutcome.of(result, preview.metrics()), Instant.now());
            return true;
        } catch (IllegalArgumentException invalidId) {
            log.warn("Invalid refactoring preview correlation {}", correlationId);
            return false;
        }
    }

    /**
     * Records a graded answer identified only by its sandbox execution id.
     * @param executionId sandbox execution identifier
     * @param result graded runner result
     */
    @Transactional
    public void recordAnswer(String executionId, RunnerResult result) {
        previews.findBySandboxExecutionId(executionId).filter(RefactoringPreviewEntity::isPending)
                .ifPresent(preview -> preview.complete(BaselineOutcome.of(result, preview.metrics()), Instant.now()));
    }

    /**
     * Records a terminal outcome using the stable request correlation.
     * @param correlationId configured correlation id
     * @param outcome completed execution evidence
     * @return whether a pending preview accepted it
     */
    @Transactional
    public boolean recordOutcomeByCorrelation(String correlationId, BaselineOutcome outcome) {
        return recordOutcomeByCorrelation(correlationId, null, outcome);
    }

    /**
     * Records a terminal outcome using the stable request correlation, only
     * when the execution it names belongs to that preview.
     * @param correlationId configured correlation id
     * @param executionId sandbox execution id, or null when it is unknown
     * @param outcome completed execution evidence
     * @return whether a pending preview accepted it
     */
    @Transactional
    public boolean recordOutcomeByCorrelation(String correlationId, String executionId, BaselineOutcome outcome) {
        if (correlationId == null || !correlationId.startsWith(RefactoringPreviewRunner.CORRELATION_PREFIX)) {
            return false;
        }
        try {
            RefactoringPreviewEntity preview = previews.findById(UUID.fromString(
                    correlationId.substring(RefactoringPreviewRunner.CORRELATION_PREFIX.length()))).orElse(null);
            if (preview == null || !preview.isPending()
                    || executionId != null && preview.getSandboxExecutionId() != null
                    && !executionId.equals(preview.getSandboxExecutionId())) {
                return false;
            }
            preview.complete(merge(preview, outcome), Instant.now());
            return true;
        } catch (IllegalArgumentException invalidId) {
            log.warn("Invalid refactoring preview correlation {}", correlationId);
            return false;
        }
    }

    /**
     * Records terminal evidence only while the preview is pending.
     * @param executionId sandbox execution identifier
     * @param outcome completed execution evidence
     */
    @Transactional
    public void recordAnswer(String executionId, BaselineOutcome outcome) {
        previews.findBySandboxExecutionId(executionId).filter(RefactoringPreviewEntity::isPending)
                .ifPresent(preview -> preview.complete(merge(preview, outcome), Instant.now()));
    }

    /**
     * Recovers executions whose completion notice was lost and expires the
     * previews that exceeded their deadline. Every row is processed in its own
     * short transaction, so one bad row cannot abort the rest of the sweep.
     */
    @Scheduled(fixedDelayString = "${app.refactoring.preview-sweep-ms:60000}")
    public void sweep() {
        recoverLostPreviews();
        failInterruptedPreviews();
    }

    /**
     * Expires one batch of previews that exceeded their recovery budget.
     */
    public void failInterruptedPreviews() {
        Instant cutoff = Instant.now().minusSeconds(MAX_RUN_SECONDS);
        List<RefactoringPreviewEntity> expired;
        try {
            expired = previews.findAllByStatusAndRequestedAtBefore(BaselineStatus.PENDING, cutoff,
                    PageRequest.of(0, EXPIRY_BATCH_SIZE));
        } catch (RuntimeException failure) {
            log.warn("The interrupted refactoring previews could not be read", failure);
            return;
        }
        for (RefactoringPreviewEntity preview : expired) {
            try {
                expire(preview.getId());
            } catch (RuntimeException failure) {
                log.warn("The refactoring preview {} could not be expired", preview.getId(), failure);
            }
        }
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private void recoverLostPreviews() {
        Instant now = Instant.now();
        Instant cutoff = now.minus(RECOVERY_RETRY_AGE);
        List<RefactoringPreviewEntity> inFlight;
        try {
            inFlight = previews.findAllByStatusAndSandboxExecutionIdIsNotNull(BaselineStatus.PENDING,
                    PageRequest.of(0, EXPIRY_BATCH_SIZE));
        } catch (RuntimeException failure) {
            log.warn("The in-flight refactoring previews could not be read", failure);
            return;
        }
        for (RefactoringPreviewEntity preview : inFlight) {
            try {
                if (preview.getRequestedAt().isBefore(cutoff)
                        && (preview.getRecoveryRequestedAt() == null
                        || preview.getRecoveryRequestedAt().isBefore(cutoff))
                        && previews.claimRecovery(preview.getId(), BaselineStatus.PENDING, cutoff, now) == 1) {
                    events.publishEvent(new RefactoringPreviewRecoveryRequested(preview.getId().toString(),
                            preview.getSandboxExecutionId()));
                }
                expire(preview.getId());
            } catch (RuntimeException failure) {
                log.warn("The refactoring preview {} could not be recovered", preview.getId(), failure);
            }
        }
    }

    private void expire(UUID previewId) {
        ownTransaction.executeWithoutResult(status -> previews.findById(previewId)
                .filter(RefactoringPreviewEntity::isPending)
                .filter(preview -> preview.getRequestedAt().plusSeconds(MAX_RUN_SECONDS).isBefore(Instant.now()))
                .ifPresent(preview -> preview.complete(
                        BaselineOutcome.failed("The preview did not finish before its deadline; run it again"),
                        Instant.now())));
    }

    private RefactoringPreviewRun runOf(String previewId) {
        RefactoringPreviewEntity preview = previews.findById(UUID.fromString(previewId)).orElse(null);
        if (preview == null || !preview.isPending()) {
            return null;
        }
        try {
            List<WorkspaceFile> files = mapper.readValue(preview.getSourceFiles(), new TypeReference<>() {
            });
            PracticalChallengeEntity challenge = challenges.findById(preview.getChallengeId()).orElse(null);
            String stackId = challenge == null ? null : challenge.getStackId();
            boolean componentsLayout = challenge != null && challenge.isComponentsLayout();
            String backendRoot = BackendProjectRoot.resolve(stackId, componentsLayout, files, "");
            return RefactoringPreviewRun.builder().previewId(previewId).challengeId(preview.getChallengeId())
                    .repositoryUrl(preview.getRepositoryUrl()).courseId(preview.getCourseId())
                    .courseCohortId(preview.getCourseCohortId())
                    .creatorId(preview.getCreatorId()).language(preview.getLanguage() == null ? null
                            : ProgrammingLanguage.valueOf(preview.getLanguage()))
                    .challengeStackId(stackId).componentsLayout(!backendRoot.isBlank())
                    .backendRoot(backendRoot)
                    .templateCommitSha(preview.getTemplateCommitSha())
                    .testsCommitSha(preview.getTestsCommitSha()).testSource(preview.getTestSource())
                    .styleChecks(storedStyleChecks(preview.getStyleChecks()))
                    .files(files).build();
        } catch (JsonProcessingException | IllegalArgumentException failure) {
            log.warn("Could not read editor files for preview {}", previewId, failure);
            return null;
        }
    }

    private static void record(RefactoringPreviewEntity preview, RefactoringPreviewHandoff handoff) {
        if (handoff.outcome() != null) {
            preview.complete(merge(preview, handoff.outcome()), Instant.now());
        } else {
            preview.recordExecutionId(handoff.executionId());
        }
    }

    private RefactoringPreviewView withComparison(RefactoringPreviewView view, RefactoringPreviewEntity preview) {
        String templateSha = preview.getTemplateCommitSha();
        String testsSha = preview.getTestsCommitSha();
        if (baselines == null || testsSha == null) {
            return view;
        }
        String sourceHash = preview.getSourceHash();
        String styleChecks = preview.getStyleChecks();
        RefactoringBaselineEntity baseline;
        if (sourceHash != null && !sourceHash.isBlank() && styleChecks != null) {
            baseline = baselines
                    .findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStyleChecksAndStatusOrderByRequestedAtDesc(
                            preview.getChallengeId(), sourceHash, testsSha, styleChecks, BaselineStatus.READY)
                    .orElse(null);
        } else if (templateSha != null) {
            baseline = baselines
                    .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                            preview.getChallengeId(), templateSha, testsSha, BaselineStatus.READY)
                    .orElse(null);
        } else {
            return view;
        }
        if (baseline == null || baseline.metrics() == null) {
            return view;
        }
        RefactoringMetrics frozen = baseline.metrics();
        RefactoringPolicy policy;
        try {
            policy = RefactoringPolicyParser.parse(preview.getDraftPolicy() != null
                    ? preview.getDraftPolicy() : baseline.getPolicyJson());
        } catch (RuntimeException invalid) {
            return view;
        }
        RefactoringMetrics draft = view.getMetrics();
        return view.toBuilder()
                .baselineMetrics(frozen)
                .complexityImprovementPct(draft == null ? null
                        : RefactoringComparison.complexityImprovementPct(frozen.complexityScore(),
                                draft.complexityScore()))
                .styleRegressionPct(draft == null ? null
                        : RefactoringComparison.styleRegressionPct(frozen.styleScore(), draft.styleScore()))
                .minComplexityImprovementPct(policy.minComplexityImprovementPct())
                .maxStyleRegressionPct(policy.maxStyleRegressionPct())
                .build();
    }

    private static BaselineOutcome merge(RefactoringPreviewEntity preview, BaselineOutcome outcome) {
        if (outcome.metrics() != null) {
            return outcome;
        }
        return new BaselineOutcome(outcome.status(), outcome.failingTests(), outcome.passingTests(),
                preview.metrics(), outcome.reason());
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
     * Loads a refactoring challenge the caller may read. Reading previews is viewing.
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
     * Loads a refactoring challenge the caller may edit. Running a preview is editing.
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
                    "Challenge is not a refactoring challenge");
        }
        return challenge;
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

    private static RefactoringDraftSnapshot validateDraft(ProjectLayout layout, String backendRoot,
            List<WorkspaceFile> files) {
        if (files == null || files.isEmpty() || files.size() > MAX_FILES) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Provide between 1 and 100 draft files");
        }
        long bytes = files.stream().filter(file -> file != null && file.content() != null)
                .mapToLong(file -> file.content().getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum();
        if (bytes > MAX_SOURCE_BYTES) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Draft must not exceed 512 KiB");
        }
        try {
            return RefactoringDraftSnapshot.of(layout, backendRoot, files);
        } catch (IllegalArgumentException invalid) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "The complete draft is incomplete or unsafe", invalid);
        } catch (InvalidRefactoringPolicyException invalidPolicy) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "The draft's tests/refactoring.yml is not a valid refactoring policy", invalidPolicy);
        }
    }

    private void requireSavedContent(PracticalChallengeEntity challenge) {
        if (workspace == null || !isPresent(challenge.getVersionCommitSha())
                || !isPresent(challenge.getTestsVersionCommitSha())) {
            return;
        }
        List<String> missing = workspace.missingContentAt(challenge, challenge.getVersionCommitSha(),
                challenge.getTestsVersionCommitSha());
        if (!missing.isEmpty()) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "The saved template is incomplete: " + String.join(", ", missing));
        }
    }

    private static void validatePreviewFile(ProjectLayout layout, WorkspaceFile file, Set<String> paths) {
        if (file == null || file.path() == null || file.content() == null || file.path().isBlank()) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Preview files need a path and content");
        }
        String path = file.path().replace('\\', '/');
        if (!paths.add(path)) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Preview files must have unique paths");
        }
        if (!SAFE_PATHS.isValid(file.path(), null) || path.contains(":")
                || RefactoringSourceSet.isTestPath(layout, path)) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Preview files must exclude tests and use safe paths");
        }
    }

    private static void validate(ProjectLayout layout, List<WorkspaceFile> files) {
        if (files == null || files.isEmpty() || files.size() > MAX_FILES) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Provide between 1 and 100 source files");
        }
        int bytes = 0;
        Set<String> paths = new HashSet<>();
        for (WorkspaceFile file : files) {
            validatePreviewFile(layout, file, paths);
            bytes += file.content().getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            if (bytes > MAX_SOURCE_BYTES) {
                break;
            }
        }
        if (bytes > MAX_SOURCE_BYTES) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Preview must not exceed 512 KiB");
        }
        if (RefactoringSourceSet.analysisFiles(layout, files).isEmpty()) {
            throw new RefactoringBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_REFACTORING_PREVIEW_INVALID,
                    "Preview requires source files of the challenge language");
        }
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}

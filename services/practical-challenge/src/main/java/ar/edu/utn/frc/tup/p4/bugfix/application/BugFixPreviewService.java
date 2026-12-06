package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import org.springframework.beans.factory.annotation.Autowired;

import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftLayout;
import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxResult;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.refactoring.application.TemplateComposition;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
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

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Owns retained preview inputs, execution handoff and bounded recovery. */
@Service
@Slf4j
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class BugFixPreviewService {

    /** Organization ownership for professor-facing challenge operations. */
    private OrganizationAccess organizationAccess;

    /** Maximum age of any preview, in seconds. */
    private static final int MAX_RUN_SECONDS = 300;

    /** Maximum number of expired previews closed per sweep run. */
    private static final int EXPIRY_BATCH_SIZE = 100;

    /** Persistent editor preview runs. */
    private final BugFixPreviewRepository previews;
    /** Challenge metadata. */
    private final PracticalChallengeJpaRepository challenges;
    /** Who may see and who may edit the challenge. */
    private final ChallengeAccessPolicy challengeAccess;
    /** Publishes committed preview requests. */
    private final ApplicationEventPublisher events;
    /** Serializes retained editor source files. */
    private final ObjectMapper mapper;
    /** Canonical read-only validation of draft grading. */
    private final DraftGradingValidator grading;
    /** Dispatches retained runs and records their handoff. */
    private final PreviewDispatch dispatcher;

    /**
     * Creates the preview component with its required adapters.
     * @param previewRepository persistent editor preview runs
     * @param challengeRepository challenge metadata and ownership
     * @param runnerProvider runner selected by the configured sandbox mode
     * @param eventPublisher publishes committed preview requests
     * @param objectMapper serializes retained editor source files
     * @param transactionManager opens short independent database transactions
     * @param gradingValidator validates the submitted grading contract
     * @param accessPolicy the access rule of the challenge
     */
    public BugFixPreviewService(BugFixPreviewRepository previewRepository, PracticalChallengeJpaRepository challengeRepository,
            ObjectProvider<BugFixPreviewRunner> runnerProvider, ApplicationEventPublisher eventPublisher, ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager, DraftGradingValidator gradingValidator,
            ChallengeAccessPolicy accessPolicy) {
        this.previews = previewRepository;
        this.challenges = challengeRepository;
        this.challengeAccess = accessPolicy;
        this.events = eventPublisher;
        this.mapper = objectMapper;
        this.grading = gradingValidator;
        TransactionTemplate ownTransaction = new TransactionTemplate(transactionManager);
        ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.dispatcher = new PreviewDispatch(previewRepository, challengeRepository, runnerProvider, objectMapper,
                ownTransaction, eventPublisher);
    }

    /**
     * Retains an authorized editor snapshot of sources and runs it against the saved tests.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param files non-test source files of the editor snapshot
     * @return the request result
     */
    @Transactional
    public BugFixPreviewView request(String challengeId, String callerId, List<WorkspaceFile> files) {
        return request(challengeId, callerId, files, PreviewTestSource.SAVED, null);
    }

    /**
     * Retains an authorized editor snapshot and schedules its execution.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param files editor files: sources only for saved tests, the complete draft for draft tests
     * @param requestedSource where the executed tests come from; saved when null
     * @param operationId save identifier, null for an optional preview
     * @return the request result
     */
    @Transactional
    public BugFixPreviewView request(String challengeId, String callerId, List<WorkspaceFile> files,
            PreviewTestSource requestedSource, String operationId) {
        return request(challengeId, callerId, files, requestedSource, operationId, null);
    }

    /**
     * Retains an authorized editor snapshot bound to its exact save request.
     * @param challengeId challenge being authored
     * @param callerId authenticated teacher identifier
     * @param files editor files: sources only for saved tests, the complete draft for draft tests
     * @param requestedSource where the executed tests come from; saved when null
     * @param operationId save identifier, null for an optional preview
     * @param saveRequestDigest SHA-256 of files, deletions, message and observed refs
     * @return the request result
     */
    @Transactional
    public BugFixPreviewView request(String challengeId, String callerId, List<WorkspaceFile> files,
            PreviewTestSource requestedSource, String operationId, String saveRequestDigest) {
        PreviewTestSource source = requestedSource == null ? PreviewTestSource.SAVED : requestedSource;
        PracticalChallengeEntity challenge = editableBugFixing(challengeId, callerId);
        ProgrammingLanguage language = ProgrammingLanguage.fromStoredName(
                challenge.getChallengeType().getProfile().getLanguage().getName()).orElseThrow(() ->
                        new BugFixBaselineException(HttpStatus.CONFLICT,
                                PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED,
                                "The challenge language does not support editor previews"));
        DraftLayout layout = DraftLayout.forLanguage(language).orElseThrow(() ->
                new BugFixBaselineException(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED,
                        "Editor previews do not support " + language + " bug-fixing challenges"));
        PreviewFileValidation.validate(layout, files, source, operationId == null);
        DraftSnapshot draft = validatedDraft(layout, source, files);
        if (draft == null && (challenge.getTestsVersionCommitSha() == null
                || challenge.getTestsVersionCommitSha().isBlank())) {
            throw new BugFixBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY,
                    "Save the hidden tests before requesting an editor preview");
        }
        // The Sandbox runs the retained files, and it refuses a composition whose grading file lacks the map, so the
        // grading file it runs is exactly the normalized one it validates. The snapshot digest stays the one of the
        // draft as the editor sent it, which is what the save compares against.
        String normalizedGrading = draft == null ? null : gradingToValidate(draft);
        List<WorkspaceFile> executed = draft == null ? files : withGrading(files, normalizedGrading);
        String serialized;
        try {
            serialized = mapper.writeValueAsString(executed);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not retain the editor draft", failure);
        }
        if (draft != null) {
            grading.validate(normalizedGrading, challenge.getOrganizationId());
        }
        BugFixPreviewRun run = BugFixPreviewRun.builder().challengeId(challengeId)
                .repositoryUrl(challenge.getRepositoryUrl()).courseId(challenge.getCourseId())
                .courseCohortId(challenge.getCourseCohortId()).creatorId(challenge.getUserCreatorId())
                .language(language).challengeStackId(challenge.getStackId()).testSource(source)
                .testsCommitSha(draft == null ? challenge.getTestsVersionCommitSha() : null)
                .templateCommitSha(challenge.getVersionCommitSha())
                .snapshotDigest(draft == null ? null : draft.digest())
                .privateTestClasses(draft == null ? null : draft.privateClasses()).build();
        BugFixPreviewEntity preview = BugFixPreviewEntity.pending(run, serialized, Instant.now());
        preview.forSave(operationId, saveRequestDigest);
        preview = previews.save(preview);
        events.publishEvent(new BugFixPreviewRequested(preview.getId().toString()));
        return BugFixPreviewView.of(preview);
    }

    /**
     * The grading file the Sandbox must accept: the draft one with the {@code suite_to_component} map its hidden test
     * folders give, which is what the save stores (issue #656). Validating the text as the editor sent it would refuse
     * a composed draft whose map is missing or stale, for example a Vitest suite of a frontend read with the Java
     * syntax of the profile, although the save would have written the map.
     * @param draft the validated draft
     * @return the grading file to validate
     */
    static String gradingToValidate(DraftSnapshot draft) {
        String raw = draft.privateTests().stream()
                .filter(file -> DraftSnapshot.GRADING_FILE.equalsIgnoreCase(file.path()))
                .findFirst().orElseThrow().content();
        List<WorkspaceFile> testsBranch = draft.privateTests().stream()
                .map(file -> DraftSnapshot.GRADING_FILE.equalsIgnoreCase(file.path())
                        ? new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, file.content()) : file)
                .toList();
        try {
            return SuiteToComponentDerivation.derive(testsBranch).orElse(raw);
        } catch (GradingSuiteMappingException refused) {
            // Never fall back to the raw text: what is validated must be what runs. Besides a suite the derivation
            // cannot assign, it refuses a map written in a shape it cannot rewrite safely
            // (PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE), which requireAssignedToSelected does not check; the save
            // refuses both the same way, so the preview tells the professor now.
            throw new BugFixBaselineException(HttpStatus.UNPROCESSABLE_ENTITY, refused.code(), refused.getMessage(),
                    refused);
        }
    }

    /**
     * The draft files with the grading file replaced by its normalized content, in the same order and paths.
     * @param files the files of the draft, as the editor sent them
     * @param grading the normalized grading file
     * @return the files the preview retains and runs
     */
    static List<WorkspaceFile> withGrading(List<WorkspaceFile> files, String grading) {
        return files.stream().map(file -> DraftSnapshot.GRADING_FILE.equalsIgnoreCase(
                file.path().replace('\\', '/')) ? new WorkspaceFile(file.path(), grading) : file).toList();
    }

    private static DraftSnapshot validatedDraft(DraftLayout layout, PreviewTestSource source,
            List<WorkspaceFile> files) {
        if (source != PreviewTestSource.DRAFT) {
            return null;
        }
        DraftSnapshot draft = DraftSnapshot.of(layout, files);
        Map<String, List<String>> unselected = draft.testsOfUnselectedComponents();
        List<String> otherMisplaced = draft.misplacedTests().stream()
                .filter(path -> unselected.values().stream().noneMatch(paths -> paths.contains(path))).toList();
        if (!otherMisplaced.isEmpty()) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED,
                    "Test sources outside the canonical test trees: " + String.join("; ", otherMisplaced));
        }
        if (!unselected.isEmpty()) {
            String component = unselected.keySet().iterator().next();
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT,
                    "Private tests of component '" + component + "' are present but the evaluation does not select"
                            + " it: select it again or remove those tests and their suite. Tests: "
                            + String.join("; ", unselected.get(component)),
                    Map.of("component", component, "components", List.copyOf(unselected.keySet())));
        }
        // An incomplete draft is told what is missing first: a suite whose hidden test is not written yet would
        // otherwise read as a suite outside every component.
        if (!draft.problems().isEmpty()) {
            throw new BugFixBaselineException(HttpStatus.BAD_REQUEST,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE,
                    "The draft is incomplete. Missing: " + String.join("; ", draft.problems()));
        }
        try {
            SuiteToComponentDerivation.requireAssignedToSelected(files);
        } catch (GradingSuiteMappingException refused) {
            throw new BugFixBaselineException(HttpStatus.UNPROCESSABLE_ENTITY, refused.code(), refused.getMessage(),
                    refused);
        }
        return draft;
    }

    /**
     * Returns the get projection.
     * @param challengeId challenge being authored
     * @param previewId stable preview identifier
     * @param callerId authenticated teacher identifier
     * @return the get result
     */
    @Transactional(readOnly = true)
    public BugFixPreviewView get(String challengeId, String previewId, String callerId) {
        visibleBugFixing(challengeId, callerId);
        try {
            return previews.findByIdAndChallengeId(UUID.fromString(previewId), challengeId)
                    .map(BugFixPreviewView::of)
                    .orElseThrow(() -> new BugFixBaselineException(HttpStatus.NOT_FOUND,
                            PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND, "Preview was not found"));
        } catch (IllegalArgumentException invalidId) {
            BugFixBaselineException failure = new BugFixBaselineException(HttpStatus.NOT_FOUND,
                    PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_FOUND, "Preview was not found");
            failure.initCause(invalidId);
            throw failure;
        }
    }

    /**
     * Hands retained inputs to the configured runner outside the database transaction.
     * @param previewId stable preview identifier
     */
    public void dispatch(String previewId) {
        dispatcher.dispatch(previewId);
    }

    /**
     * Checks whether an execution still belongs to a pending preview.
     * @param executionId sandbox execution identifier
     * @return whether the preview is still pending
     */
    @Transactional(readOnly = true)
    public boolean isAwaiting(String executionId) {
        return executionId != null && previews.findBySandboxExecutionId(executionId)
                .map(BugFixPreviewEntity::isPending).orElse(false);
    }

    /**
     * Completes a preview even when the event precedes execution-id persistence.
     * @param correlationId configured correlation id
     * @param result configured result
     * @return the record sandbox answer by correlation result
     */
    @Transactional
    public boolean recordSandboxAnswerByCorrelation(String correlationId, SandboxResult result) {
        BaselineOutcome outcome = result.isGraded() ? BaselineOutcome.of(result.getRunnerResult())
                : BaselineOutcome.failed("The sandbox could not grade the preview: " + result.getUngradedFeedback());
        return recordOutcomeByCorrelation(correlationId, outcome);
    }

    /**
     * Records a terminal outcome using the stable request correlation.
     * @param correlationId configured correlation id
     * @param outcome completed execution evidence
     * @return the record outcome by correlation result
     */
    @Transactional
    public boolean recordOutcomeByCorrelation(String correlationId, BaselineOutcome outcome) {
        if (correlationId == null || !correlationId.startsWith(BugFixPreviewRunner.CORRELATION_PREFIX)) {
            return false;
        }
        try {
            BugFixPreviewEntity preview = previews.findById(UUID.fromString(
                    correlationId.substring(BugFixPreviewRunner.CORRELATION_PREFIX.length()))).orElse(null);
            if (preview == null || !preview.isPending()) {
                return false;
            }
            preview.complete(outcome, Instant.now());
            return true;
        } catch (IllegalArgumentException invalidId) {
            log.warn("Invalid bug-fix preview correlation {}", correlationId);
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
        previews.findBySandboxExecutionId(executionId).filter(BugFixPreviewEntity::isPending)
                .ifPresent(preview -> preview.complete(outcome, Instant.now()));
    }

    /**
     * Expires one batch of previews that exceeded their recovery budget per
     * run; the job runs every minute, so a larger backlog drains over the next
     * runs without depending on when the expired rows are flushed.
     */
    @Scheduled(fixedDelayString = "PT1M")
    public void sweepPreviews() {
        var pending = previews.findAllByStatusAndSandboxExecutionIdIsNotNull(
                BugFixPreviewStatus.PENDING, PageRequest.of(0, EXPIRY_BATCH_SIZE,
                        org.springframework.data.domain.Sort.by("requestedAt")));
        pending.forEach(dispatcher::requestRecovery);
        dispatcher.transactions.executeWithoutResult(status -> failInterruptedPreviews());
    }

    /** Expires previews that remain pending after recovery. */
    @Transactional
    public void failInterruptedPreviews() {
        Instant cutoff = Instant.now().minusSeconds(MAX_RUN_SECONDS);
        previews.findAllByStatusAndRequestedAtBefore(BugFixPreviewStatus.PENDING, cutoff,
                        PageRequest.of(0, EXPIRY_BATCH_SIZE))
                .forEach(preview -> preview.complete(
                        BaselineOutcome.failed(BugFixPreviewErrors.DEADLINE),
                        Instant.now()));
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
     * Wires the template reader that gives the composition of a web challenge, without changing isolated unit
     * construction. It is a provider, resolved when a preview is dispatched, because the workspace service itself
     * depends on this one through the save guard: injecting it directly makes the context unable to start. Without
     * it a web challenge is not dispatched, because its stacks cannot be determined.
     * @param workspaceProvider template reader, looked up lazily
     */
    @Autowired(required = false)
    public void setWorkspace(ObjectProvider<WorkspaceService> workspaceProvider) {
        this.dispatcher.workspace = workspaceProvider;
    }

    /**
     * Loads a bug-fixing challenge the caller may read. Reading previews is viewing.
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
     * Loads a bug-fixing challenge the caller may edit. Running a preview is editing.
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
                    "Challenge is not a bug-fixing challenge");
        }
        return challenge;
    }

    /** Dispatches retained preview runs and records their handoff. */
    private static final class PreviewDispatch {

        /** Persistent editor preview runs. */
        private final BugFixPreviewRepository previews;
        /** Challenges, read for the web stack that keeps a service from being run as a console. */
        private final PracticalChallengeJpaRepository challenges;
        /** Runner selected by the configured sandbox mode. */
        private final ObjectProvider<BugFixPreviewRunner> runners;
        /** Serializes retained editor source files. */
        private final ObjectMapper mapper;
        /** Short independent transactions around runner I/O. */
        private final TransactionTemplate transactions;
        /** Publishes recovery requests. */
        private final ApplicationEventPublisher recoveryEvents;
        /** Reads the template at the saved commits, where the composition of a web challenge lives; may be null. */
        private volatile ObjectProvider<WorkspaceService> workspace;

        private PreviewDispatch(BugFixPreviewRepository previewRepository,
                PracticalChallengeJpaRepository challengeRepository,
                ObjectProvider<BugFixPreviewRunner> runnerProvider,
                ObjectMapper objectMapper, TransactionTemplate transactionTemplate,
                ApplicationEventPublisher eventPublisher) {
            this.recoveryEvents = eventPublisher;
            this.previews = previewRepository;
            this.challenges = challengeRepository;
            this.runners = runnerProvider;
            this.mapper = objectMapper;
            this.transactions = transactionTemplate;
        }

        /**
         * Asks for the recovery of a preview whose Sandbox execution may have finished while the service was down.
         * A failure to publish the request is logged and never propagates, because recovery is best effort.
         *
         * @param preview the pending preview to recover
         */
        private void requestRecovery(BugFixPreviewEntity preview) {
            try {
                recoveryEvents.publishEvent(new BugFixPreviewRecoveryRequested(preview.getId().toString(),
                        preview.getSandboxExecutionId()));
            } catch (RuntimeException failure) {
                log.warn("Could not recover bug-fix preview {}", preview.getId(), failure);
            }
        }

        /**
         * Hands a pending preview to the runner and records what comes back. The run is read inside a transaction,
         * enriched with its composition outside it, and the outcome is written in a second transaction; a missing
         * runner, a runner that throws or one that returns nothing each end the preview as failed instead of
         * leaving it pending.
         *
         * @param previewId identifier of the stored preview to run
         */
        private void dispatch(String previewId) {
            BugFixPreviewRun stored = transactions.execute(status -> runOf(previewId));
            if (stored == null) {
                transactions.executeWithoutResult(status -> previews.findById(UUID.fromString(previewId))
                        .filter(BugFixPreviewEntity::isPending).ifPresent(preview -> preview.complete(
                                BaselineOutcome.failed("The editor draft could not be loaded; run the preview again"),
                                Instant.now())));
                return;
            }
            // Read outside the transaction, so a web challenge travels with its component stacks and a preview
            // redispatched after a restart sends the same ones.
            BugFixPreviewRun run = stored.toBuilder().composition(compositionOf(stored)).build();
            final AtomicReference<BugFixPreviewHandoff> handoff = new AtomicReference<>();
            try {
                BugFixPreviewRunner runner = runners.getIfAvailable();
                handoff.set(runner == null
                        ? BugFixPreviewHandoff.ended(BaselineOutcome.failed("No preview runner is configured"))
                        : runner.start(run));
            } catch (RuntimeException failure) {
                log.warn("Could not dispatch preview {}", previewId, failure);
                handoff.set(BugFixPreviewHandoff.ended(BaselineOutcome.failed("The preview could not be started")));
            }
            BugFixPreviewHandoff result = handoff.get();
            if (result == null) {
                result = BugFixPreviewHandoff.ended(BaselineOutcome.failed("The preview runner returned no result"));
            }
            BugFixPreviewHandoff finalResult = result;
            transactions.executeWithoutResult(status -> previews.findById(UUID.fromString(previewId))
                    .filter(BugFixPreviewEntity::isPending).ifPresent(preview -> record(preview, finalResult)));
        }

        /**
         * The composition a preview of a web challenge runs with: the one the submitted draft carries, or, when it
         * carries none (a preview of saved tests sends sources only), the one at the saved commits.
         *
         * @param run the preview being dispatched
         * @return the composition, or null when neither the draft nor the saved commits carry a readable one
         */
        private CompositionDocument compositionOf(BugFixPreviewRun run) {
            Optional<CompositionDocument> submitted = run.getFiles() == null ? Optional.empty()
                    : run.getFiles().stream().filter(file -> CompositionDocument.PATH.equals(file.path())
                            && file.content() != null).findFirst().flatMap(file -> parse(file.content()));
            // A console challenge reads it too: its composition may grade a frontend with a stack of its own.
            WorkspaceService reader = workspace == null ? null : workspace.getIfAvailable();
            return submitted.or(() -> TemplateComposition.read(reader, run.getChallengeId(),
                    run.getTemplateCommitSha(), run.getTestsCommitSha())).orElse(null);
        }

        /**
         * Reads the public composition document of a draft.
         *
         * @param json the content of {@code .tpi/composition.json}
         * @return the document, or empty when it cannot be parsed, so the caller falls back to the saved one
         */
        private static Optional<CompositionDocument> parse(String json) {
            try {
                return Optional.of(CompositionParser.parsePublic(json.getBytes(StandardCharsets.UTF_8)).document());
            } catch (InvalidCompositionException unreadable) {
                return Optional.empty();
            }
        }

        /**
         * The template commit a preview runs with: the one captured when it was requested, so a save in between
         * cannot change its composition. A preview stored before it was captured falls back to the commit of the
         * challenge now, as it always did.
         *
         * @param preview the stored preview
         * @param challenge the challenge now, or null when it is gone
         * @return the template commit, or null when neither is known
         */
        private static String templateCommitOf(BugFixPreviewEntity preview, PracticalChallengeEntity challenge) {
            if (preview.getTemplateCommitSha() != null && !preview.getTemplateCommitSha().isBlank()) {
                return preview.getTemplateCommitSha();
            }
            return challenge == null ? null : challenge.getVersionCommitSha();
        }

        /**
         * Rebuilds what the runner needs from the stored preview: the editor files, the commits and the stack of
         * the challenge, which decides how a web challenge is run.
         *
         * @param previewId identifier of the stored preview
         * @return the run, or null when the preview is gone, no longer pending or its files cannot be read
         */
        private BugFixPreviewRun runOf(String previewId) {
            BugFixPreviewEntity preview = previews.findById(UUID.fromString(previewId)).orElse(null);
            if (preview == null || !preview.isPending()) {
                return null;
            }
            try {
                List<WorkspaceFile> files = mapper.readValue(preview.getSourceFiles(), new TypeReference<>() { });
                PracticalChallengeEntity challenge = challenges.findById(preview.getChallengeId()).orElse(null);
                return BugFixPreviewRun.builder().previewId(previewId).challengeId(preview.getChallengeId())
                        .repositoryUrl(preview.getRepositoryUrl()).courseId(preview.getCourseId())
                        .courseCohortId(preview.getCourseCohortId())
                        .creatorId(preview.getCreatorId()).language(preview.getLanguage() == null ? null
                                : ProgrammingLanguage.valueOf(preview.getLanguage()))
                        .challengeStackId(challenge == null ? null : challenge.getStackId())
                        .templateCommitSha(templateCommitOf(preview, challenge))
                        .testsCommitSha(preview.getTestsCommitSha()).files(files).testSource(preview.getTestSource())
                        .snapshotDigest(preview.getSnapshotDigest())
                        .privateTestClasses(preview.getTestSource() == PreviewTestSource.DRAFT
                                ? preview.privateTestClassNames() : null)
                        .build();
            } catch (JsonProcessingException | IllegalArgumentException failure) {
                log.warn("Could not read editor files for preview {}", previewId, failure);
                return null;
            }
        }

        /**
         * Stores the answer of the runner: a finished outcome completes the preview, otherwise the execution id the
         * Sandbox returned is kept so the result can be recovered later.
         *
         * @param preview the pending preview to update
         * @param handoff what the runner answered
         */
        private static void record(BugFixPreviewEntity preview, BugFixPreviewHandoff handoff) {
            if (handoff.outcome() != null) {
                preview.complete(handoff.outcome(), Instant.now());
            } else {
                preview.recordExecutionId(handoff.executionId());
            }
        }
    }
}

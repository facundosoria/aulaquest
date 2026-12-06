package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringTestFilesResolver;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchOutcome;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.instructortests.InstructorTestFilesProvider;
import ar.edu.utn.frc.tup.p4.engine.input.SandboxRequestMapper;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.EngineInputNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRequestException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Application service behind the evaluation endpoint: checks the attempt
 * being evaluated (the student's own attempt, or one of a course the professor
 * teaches), validates the snapshot, resolves the rubric and the
 * secret tests server side, runs the engine, stores the correction and
 * shapes the answer. The engine itself stays stateless; this is where its
 * result reaches the database. The submission id of the request is the id of
 * the attempt. With a synchronous sandbox the answer is final; with an
 * asynchronous one the evaluation is stored as partial, handed to the way
 * there, and completed later by the consumer of the sandbox result.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.CognitiveComplexity", "PMD.GodClass"})
public class EvaluationService {

    /**
     * Stored attempts.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Validates the snapshot and prepares it for the engine.
     */
    private final SandboxRequestMapper requestMapper;

    /**
     * Read policy of an attempt, shared with the attempt detail and the correction
     * read: the owner, an assigned teacher of its course, or a service caller.
     */
    private final AttemptReadAccessPolicy accessPolicy;

    /**
     * Resolves the instructor's JUnit test sources of a challenge, the same way the
     * asynchronous path does.
     */
    private final InstructorTestFilesProvider testFilesProvider;

    /** Server-owned attempt binding; client selectors cannot replace it. */
    private final EvaluationRubricService rubrics;

    /**
     * The engine core.
     */
    private final EngineService engineService;

    /** Resolves template version bindings for attempts. */
    private final AttemptTemplateBindingService templateBindings;

    /** Applies the bug-fixing grading rule. */
    private final BugFixGrading bugFixGrading;

    /** Reads the immutable delivered source snapshot for asynchronous grading. */
    private final WorkspaceService workspaceService;

    /**
     * Stores the correction of an evaluation.
     */
    private final EngineCorrectionWriter correctionWriter;

    /**
     * Runs the short database transactions of the asynchronous evaluation: the
     * pending correction, and later the id of the sandbox run, each on its own.
     * The sandbox hand-off between them runs with no transaction open, so the
     * external I/O never holds a connection.
     */
    private final TransactionTemplate transactionTemplate;

    /** Applies the refactoring grading rule. Null in unit-built instances without the module. */
    private RefactoringGrading refactoringGrading;

    /** Refactoring-only analyzers. Null in unit-built instances without the module. */
    private RefactoringStaticAnalysis refactoringStaticAnalysis;

    /** Resolves the layout of the challenge language. Null in unit-built instances. */
    private ToolchainRegistry toolchains;

    /** Resolves pinned refactoring tests without touching the global provider. Null in unit-built instances. */
    private RefactoringTestFilesResolver refactoringTestFiles;

    /**
     * Wires the refactoring grading rule.
     * @param grading the refactoring rule
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRefactoringGrading(RefactoringGrading grading) {
        this.refactoringGrading = grading;
    }

    /**
     * Wires the refactoring-only static analysis.
     * @param analysis the refactoring static-analysis capability
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRefactoringStaticAnalysis(RefactoringStaticAnalysis analysis) {
        this.refactoringStaticAnalysis = analysis;
    }

    /**
     * Wires the toolchains used to resolve the challenge layout.
     * @param toolchainRegistry the enabled toolchains
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setToolchains(ToolchainRegistry toolchainRegistry) {
        this.toolchains = toolchainRegistry;
    }

    /**
     * Wires the refactoring-scoped test resolver.
     * @param resolver the resolver
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRefactoringTestFiles(RefactoringTestFilesResolver resolver) {
        this.refactoringTestFiles = resolver;
    }

    /**
     * Evaluates one solution of an attempt. A final correction is stored;
     * one still waiting for the sandbox is not, as nothing completes it yet.
     * @param request the solution and what to evaluate it against
     * @param callerId the id of the authenticated caller
     * @param student whether the caller is a student, limited to own attempts
     * @return the evaluation, without any test content
     * @throws AttemptNotFoundException if the attempt is missing or not theirs
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException
     *         if a professor is not an assigned teacher of the attempt's course
     * @throws InvalidEvaluationRequestException if the request is invalid or names another challenge
     * @throws EngineInputNotFoundException if the profile or tests are unknown
     */
    public EvaluationResponse evaluate(EvaluationRequest request, String callerId, boolean student) {
        AttemptEntity attempt = findAttempt(request.getSubmissionId(), callerId, student);
        String challengeId = attempt.getPracticalChallenge().getId();
        requireSameChallenge(request.getChallengeId(), challengeId, attempt.motorChallengeId());
        if (engineService.isAsynchronous()) {
            List<SourceFile> files = requestMapper.validated(workspaceService.getFrozenSubmissionFiles(attempt).stream()
                            .map(file -> SourceFile.builder().path(file.path()).content(file.content()).build()).toList());
            BugFixEvaluationReferences references = referencesOf(attempt);
            RefactoringEvaluationReferences refactoringReferences = refactoringReferencesOf(attempt);
            EvaluationProfile profile = resolveProfile(request, attempt);
            return evaluateAsynchronously(attempt, files, staticFiles(attempt, profile.getLanguage(), files),
                    profile, references, refactoringReferences, refactoringRegistry(attempt));
        }
        List<SourceFile> files = requestMapper.toSourceFiles(request);
        EvaluationProfile profile = resolveProfile(request, attempt);
        BugFixEvaluationReferences references = referencesOf(attempt);
        RefactoringEvaluationReferences refactoringReferences = refactoringReferencesOf(attempt);
        String pinnedTests = references != null ? references.testsSha()
                : refactoringReferences == null ? null : refactoringReferences.testsSha();
        String pinnedTemplate = references != null ? references.templateSha()
                : refactoringReferences == null ? null : refactoringReferences.templateSha();
        List<FileContent> testFiles = refactoringReferences != null && refactoringTestFiles != null
                ? refactoringTestFiles.pinnedTests(attempt.getPracticalChallenge(), pinnedTemplate, pinnedTests)
                : pinnedTests != null
                ? testFilesProvider.fetchPinnedTestFiles(challengeId, pinnedTemplate, pinnedTests)
                : profile.getLanguage() == ProgrammingLanguage.JAVASCRIPT
                ? testFilesProvider.fetchLocalTestFiles(challengeId, profile.getLanguage())
                : testFilesProvider.fetchTestFiles(challengeId);
        if (testFiles.isEmpty()) {
            // Fail closed: a solution graded against no tests must not come out as correct.
            throw new EngineInputNotFoundException("Challenge tests", challengeId);
        }

        StaticAnalyzerRegistry registry = refactoringRegistry(attempt);
        List<SourceFile> staticFiles = staticFiles(attempt, profile.getLanguage(), files);
        EngineResult computed = registry == null
                ? engineService.evaluate(attempt.getId(), files, testFiles, profile)
                : engineService.evaluate(attempt.getId(), files, staticFiles, testFiles, profile, registry);
        if (references != null) {
            computed = pin(computed, references);
        }
        if (refactoringReferences != null) {
            computed = pin(computed, refactoringReferences);
        }
        EngineResult result = bugFixGrading.apply(attempt.getPracticalChallenge(), computed,
                references == null ? null : references.typeRuleVersion());
        if (refactoringGrading != null) {
            result = refactoringGrading.apply(attempt.getPracticalChallenge(), result);
        }
        if (result.getStatus() != EngineResultStatus.PARTIAL_PENDING) {
            correctionWriter.save(attempt, profile, result);
        }
        return EvaluationResponse.from(result, profile.getId());
    }

    private EvaluationResponse evaluateAsynchronously(AttemptEntity attempt, List<SourceFile> files,
            List<SourceFile> staticFiles, EvaluationProfile profile, BugFixEvaluationReferences references,
            RefactoringEvaluationReferences refactoringReferences, StaticAnalyzerRegistry registry) {
        EngineResult partial = registry == null
                ? engineService.evaluateStatic(staticFiles, profile)
                : engineService.evaluateStatic(staticFiles, profile, registry);
        if (references != null) {
            partial = pin(partial, references);
        }
        if (refactoringReferences != null) {
            partial = pin(partial, refactoringReferences);
        }
        EngineResult pending = partial;
        EngineCorrectionEntity correction = transactionTemplate.execute(
                status -> correctionWriter.lockAndFindInFlight(attempt.getId())
                        .orElseGet(() -> correctionWriter.save(attempt, profile, pending)));
        if (alreadyHandedOver(correction)) {
            log.info("Attempt {} already has correction {} with a sandbox run; this hand-over is a repeat",
                    attempt.getId(), correction.getId());
            return EvaluationResponse.from(partial, profile.getId());
        }
        dispatchAndRecordRunId(correction, attempt.getId(), files, profile, partial.getEvaluatedTestsCommitSha());
        return EvaluationResponse.from(partial, profile.getId());
    }

    private static boolean alreadyHandedOver(EngineCorrectionEntity correction) {
        return correction != null && correction.getExecution() != null
                && correction.getExecution().getSandboxExecutionId() != null;
    }

    /**
     * Hands the solution to the sandbox outside any transaction and, when the way
     * there brings back the id of the run, records it in a short transaction
     * afterwards. The sandbox side resolves the secret tests of the challenge, so
     * the hand-off also reaches the Git provider; keeping it outside the
     * transaction means no connection is held during that external I/O. Without
     * an id (the way there did not give one) the row is left as it is.
     * @param correction the pending correction, whose execution receives the id
     * @param attemptId the attempt id, handed to the way there
     * @param files the solution's files
     * @param profile the rubric being applied
     * @param testsSha captured immutable test commit, or null for ordinary challenges
     */
    private void dispatchAndRecordRunId(EngineCorrectionEntity correction, String attemptId, List<SourceFile> files,
            EvaluationProfile profile, String testsSha) {
        try {
            DispatchOutcome outcome = testsSha == null
                    ? engineService.dispatchOnly(attemptId, files, profile)
                    : engineService.dispatchOnly(attemptId, files, profile, testsSha);
            if (outcome.isPending() && outcome.getSandboxExecutionId() != null) {
                transactionTemplate.executeWithoutResult(status -> correctionWriter
                        .recordSandboxExecutionId(correction.getId(), outcome.getSandboxExecutionId()));
            }
        } catch (RuntimeException sandboxUnavailable) {
            // An outage never gets here (the dispatcher turns it into a pending outcome), so this is unexpected.
            log.error("The solution of attempt {} could not be handed to the sandbox; it stays partial",
                    attemptId, sandboxUnavailable);
        }
    }

    /** Reads the immutable inputs captured before test reads or sandbox dispatch.
     * @param attempt attempt being evaluated
     * @return the pinned bug-fixing inputs, or null for another challenge type
     */
    private BugFixEvaluationReferences referencesOf(AttemptEntity attempt) {
        if (!BugFixGrading.isBugFixing(attempt.getPracticalChallenge())) {
            return null;
        }
        String templateSha = templateBindings.templateVersion(attempt);
        java.util.UUID storedBaseline = templateBindings.bugFixBaselineId(attempt);
        if (storedBaseline != null) {
            String baselineId = storedBaseline.toString();
            var baseline = bugFixGrading.baselineForAttempt(baselineId, attempt.getPracticalChallenge(), templateSha);
            return new BugFixEvaluationReferences(templateSha, baseline.getTestsCommitSha(), baselineId,
                    templateBindings.typeRuleVersion(attempt));
        }
        String testsSha = attempt.getPracticalChallenge().getTestsVersionCommitSha();
        String baselineId = bugFixGrading.pinBaseline(attempt.getPracticalChallenge(), templateSha, testsSha);
        return new BugFixEvaluationReferences(templateSha, testsSha, baselineId,
                templateBindings.typeRuleVersion(attempt));
    }

    private static EngineResult pin(EngineResult result, BugFixEvaluationReferences references) {
        return result.toBuilder().evaluatedTemplateCommitSha(references.templateSha())
                .evaluatedTestsCommitSha(references.testsSha()).evaluatedBaselineId(references.baselineId()).build();
    }

    private static EngineResult pin(EngineResult result, RefactoringEvaluationReferences references) {
        return result.toBuilder().evaluatedTemplateCommitSha(references.templateSha())
                .evaluatedTestsCommitSha(references.testsSha())
                .evaluatedRefactoringBaselineId(references.baselineId()).build();
    }

    /**
     * Reads the immutable refactoring inputs captured before test reads.
     * @param attempt attempt being evaluated
     * @return the pinned refactoring inputs, or null for another challenge type
     */
    private RefactoringEvaluationReferences refactoringReferencesOf(AttemptEntity attempt) {
        if (refactoringGrading == null || !RefactoringGrading.isRefactoring(attempt.getPracticalChallenge())) {
            return null;
        }
        String templateSha = templateBindings.templateVersion(attempt);
        String boundTestsSha = templateBindings.refactoringTestsCommitSha(attempt);
        String boundSourceHash = templateBindings.refactoringSourceHash(attempt);
        java.util.UUID storedBaseline = templateBindings.refactoringBaselineId(attempt);
        if (storedBaseline == null || boundTestsSha == null) {
            throw new RefactoringBaselineException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY,
                    "The attempt has no pinned refactoring baseline");
        }
        String baselineId = storedBaseline.toString();
        var baseline = refactoringGrading.baselineForAttempt(baselineId, attempt.getPracticalChallenge(),
                templateSha, boundTestsSha, boundSourceHash);
        return new RefactoringEvaluationReferences(templateSha, baseline.getTestsCommitSha(), baselineId);
    }

    private StaticAnalyzerRegistry refactoringRegistry(AttemptEntity attempt) {
        if (refactoringGrading == null || refactoringStaticAnalysis == null
                || !RefactoringGrading.isRefactoring(attempt.getPracticalChallenge())) {
            return null;
        }
        return refactoringStaticAnalysis.registry();
    }

    private List<SourceFile> staticFiles(AttemptEntity attempt, ProgrammingLanguage language,
            List<SourceFile> files) {
        if (refactoringGrading == null || !RefactoringGrading.isRefactoring(attempt.getPracticalChallenge())) {
            return files;
        }
        ProjectLayout layout = toolchains == null ? JavaProjectLayout.INSTANCE
                : toolchains.layoutOf(language.templateLanguage());
        return RefactoringSourceSet.analysisSourceFiles(layout, files);
    }

    private AttemptEntity findAttempt(String attemptId, String callerId, boolean student) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (student) {
            accessPolicy.authorize(attempt, callerId, true, false,
                    AttemptReadAccessPolicy.NonOwnerAnswer.NOT_FOUND);
        } else {
            accessPolicy.authorizeAssignedTeacher(attempt, callerId);
        }
        return attempt;
    }

    /**
     * Rejects a request that names a challenge other than the attempt's one, so the
     * tests of the attempt's challenge are the only ones that grade it. The attempt's
     * challenge is its variant row or the Motor id that row shares with its pool.
     * @param requested the challenge the request names, may be null or blank
     * @param attemptChallengeId the id of the attempt's variant row, the authority
     * @param motorChallengeId the Motor id of the attempt's variant row
     * @throws InvalidEvaluationRequestException if the request names another challenge
     */
    private static void requireSameChallenge(String requested, String attemptChallengeId,
            String motorChallengeId) {
        if (isPresent(requested) && !requested.equals(attemptChallengeId)
                && !requested.equals(motorChallengeId)) {
            throw new InvalidEvaluationRequestException("The challenge " + requested
                    + " of the request does not match the attempt's challenge " + attemptChallengeId);
        }
    }

    private EvaluationProfile resolveProfile(EvaluationRequest request, AttemptEntity attempt) {
        return rubrics.forEvaluation(attempt.getId(), request.getLanguage());
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}

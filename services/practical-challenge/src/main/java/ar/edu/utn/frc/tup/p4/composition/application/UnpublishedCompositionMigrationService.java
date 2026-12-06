package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixBaselineRepository;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.refactoring.infrastructure.RefactoringBaselineRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChangeKind;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteBusyException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteIntent;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteRecoveryException;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryInoperableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.HiddenTestRelocationConflictException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.StackTemplateLayout;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * One-off rewrite of the tests branch of the challenges nobody published yet, so a composition v2 written before the
 * suite mapping and the source root existed still gets both, and a stack challenge provisioned while its classic
 * hidden tests stayed outside the backend component gets them moved under {@code tests/components/<id>/}.
 *
 * <p>Only an unpublished challenge moves. A publication froze its commits, so a published one is left alone; one
 * without a composition, without an evaluation or without a selected component has nothing to map. The bytes are the
 * ones {@link SuiteToComponentDerivation} derives from the hidden test folders and {@link EvaluationDocumentWriter}
 * writes, so a second run finds nothing to change and creates no commit.
 *
 * <p>The write goes through the shared template ledger: the migration acquires the same guard as web authoring and
 * the teacher Git proxy, journals the tests ref, journals the prepared commit and moves the ref only while it still
 * points at the commit it read. A moved ref skips the challenge instead of overwriting it.
 *
 * <p>A bug-fixing or refactoring baseline and a first Sandbox dispatch are bound to a tests commit. Retest compares
 * the current tests of the challenge with the pinned one, so moving a commit an attempt already used would make that
 * attempt look outdated. Such a challenge is skipped and reported, never silently rewritten.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.GodClass", "PMD.CyclomaticComplexity",
        "PMD.CognitiveComplexity", "PMD.AvoidLiteralsInIfCondition", "PMD.TooManyFields"})
public class UnpublishedCompositionMigrationService {

    /** Full ref name of the public template branch. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref name of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Full ref name of the legacy private tests branch. */
    private static final String LEGACY_TESTS_REF = "refs/heads/test";

    /** Short name of the private tests branch. */
    private static final String TESTS_BRANCH = "tests";

    /** Repository relative name the grading file has on the tests branch, at its root. */
    private static final String GRADING_FILE_NAME = "grading.yml";

    /** Message prefix of the commit the migration writes. */
    private static final String COMMIT_MESSAGE = "chore(composition): map suites and source roots of ";

    /** Challenge rows. */
    private final PracticalChallengeJpaRepository challenges;

    /** Durable publications, so a frozen challenge is never rewritten. */
    private final PublicationStore publications;

    /** Runs against the original code of bug-fixing challenges. */
    private final BugFixBaselineRepository bugFixBaselines;

    /** Runs against the starter of refactoring challenges. */
    private final RefactoringBaselineRepository refactoringBaselines;

    /** Attempts pinned to a tests commit by their first Sandbox dispatch. */
    private final CompositionTestsPins pinnedTests;

    /** Institutional template Git configuration, owned by Backoffice. */
    private final OrganizationGitRepositoryConfigPort organizationConfigs;

    /** Resolves the Git provider adapter. */
    private final GitProviderFactory providers;

    /** Authoritative branch map of the challenge template. */
    private final TemplateRefReader refReader;

    /** Shared compare-and-swap guard and ledger of template writes. */
    private final TemplateWriteCoordinator writeCoordinator;

    /** Identity of the commit the migration writes. */
    private final CompositionMigrationProperties properties;

    /**
     * Migrates the requested batch. It never runs by itself: only this explicit call starts it, and a dry run writes
     * nothing.
     * @param request the batch and whether to only report the changes
     * @return one outcome per challenge, in the order they were processed
     */
    @PreAuthorize("hasRole('ADMIN')")
    public CompositionMigrationReport migrate(CompositionMigrationCommand request) {
        CompositionMigrationCommand effective = request == null
                ? new CompositionMigrationCommand(false, List.of()) : request;
        List<CompositionMigrationOutcome> outcomes = new ArrayList<>();
        for (String challengeId : targets(effective)) {
            outcomes.add(migrateOne(challengeId, effective.dryRun()));
        }
        return new CompositionMigrationReport(effective.dryRun(), outcomes);
    }

    private List<String> targets(CompositionMigrationCommand request) {
        if (!request.challengeIds().isEmpty()) {
            return request.challengeIds();
        }
        return challenges.findAll(Sort.by(Sort.Direction.ASC, "id")).stream()
                .map(PracticalChallengeEntity::getId).toList();
    }

    private CompositionMigrationOutcome migrateOne(String challengeId, boolean dryRun) {
        try {
            return migrateChallenge(challengeId, dryRun);
        } catch (OrganizationGitRepositoryNotConfiguredException | OrganizationGitRepositoryInoperableException
                | OrganizationGitRepositoryUnavailableException missingConfiguration) {
            return failed(challengeId, CompositionMigrationReason.ORGANIZATION_UNAVAILABLE,
                    "The institutional template Git configuration of the organization cannot be resolved", null);
        } catch (RuntimeException failure) {
            log.warn("COMPOSITION_MIGRATION_FAILED challengeId={} failure={}", challengeId,
                    failure.getClass().getSimpleName());
            return failed(challengeId, CompositionMigrationReason.INTERNAL_ERROR,
                    failure.getClass().getSimpleName(), null);
        }
    }

    private CompositionMigrationOutcome migrateChallenge(String challengeId, boolean dryRun) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId).orElse(null);
        if (challenge == null) {
            return skipped(challengeId, CompositionMigrationReason.CHALLENGE_NOT_FOUND,
                    "The challenge does not exist", null);
        }
        if (publications.findLatest(challengeId).isPresent()) {
            return skipped(challengeId, CompositionMigrationReason.PUBLISHED,
                    "The challenge has a publication, so its commits stay frozen",
                    challenge.getTestsVersionCommitSha());
        }
        if (!challenge.isReady() || !isPresent(challenge.getRepositoryUrl())) {
            return skipped(challengeId, CompositionMigrationReason.REPOSITORY_NOT_READY,
                    "The challenge repository is not provisioned yet", null);
        }
        GitCourseConfig courseConfig = organizationConfigs.resolve(challenge.getOrganizationId()).asCourseConfig();
        GitProviderPort provider = providers.getProvider(courseConfig.providerType());
        if (!provider.supportsPreparedRefUpdate()) {
            return failed(challengeId, CompositionMigrationReason.UNSUPPORTED_PROVIDER,
                    "The Git provider cannot prepare a commit and move a ref with compare-and-swap", null);
        }
        TemplateRefMap observed = refReader.readBranchRefs(challengeId);
        String testsSha = observed.sha(TESTS_REF).orElse(null);
        if (testsSha == null) {
            boolean legacy = observed.contains(LEGACY_TESTS_REF);
            return skipped(challengeId, legacy ? CompositionMigrationReason.LEGACY_TESTS_BRANCH
                            : CompositionMigrationReason.NO_TESTS_BRANCH,
                    legacy ? "Only the legacy test branch exists; the next save moves it to the tests branch"
                            : "The challenge has no tests branch", null);
        }
        String mainSha = observed.sha(MAIN_REF).orElse(null);
        WorkspaceFile compositionFile = mainSha == null ? null : single(
                provider.getRepositoryFiles(courseConfig, challenge.getRepositoryUrl(), mainSha),
                CompositionDocument.PATH);
        if (compositionFile == null || compositionFile.content() == null) {
            return skipped(challengeId, CompositionMigrationReason.NO_COMPOSITION,
                    "The challenge has no public composition", testsSha);
        }
        CompositionDocument topology;
        try {
            topology = CompositionParser.parsePublic(compositionFile.content().getBytes(StandardCharsets.UTF_8))
                    .document();
        } catch (InvalidCompositionException unreadable) {
            return failed(challengeId, CompositionMigrationReason.INVALID_COMPOSITION,
                    "The public composition of the challenge cannot be read", testsSha);
        }
        List<WorkspaceFile> branchFiles = provider.getRepositoryFiles(courseConfig, challenge.getRepositoryUrl(),
                testsSha);
        WorkspaceFile evaluationFile = single(branchFiles, EvaluationDocument.PATH);
        if (evaluationFile == null) {
            return skipped(challengeId, CompositionMigrationReason.NO_EVALUATION,
                    "The tests branch has no private evaluation", testsSha);
        }
        EvaluationDocument evaluation;
        try {
            evaluation = CompositionParser.parseEvaluation(
                    Objects.requireNonNullElse(evaluationFile.content(), "").getBytes(StandardCharsets.UTF_8))
                    .document();
        } catch (InvalidCompositionException unreadable) {
            return failed(challengeId, CompositionMigrationReason.INVALID_EVALUATION,
                    "The private evaluation of the challenge cannot be read", testsSha);
        }
        if (evaluation.selectedComponents() == null || evaluation.selectedComponents().isEmpty()) {
            return skipped(challengeId, CompositionMigrationReason.NO_SELECTED_COMPONENTS,
                    "The evaluation does not select the components that are graded", testsSha);
        }
        PlannedComposition planned = plan(challenge, topology, evaluation, branchFiles, testsSha);
        if (planned.outcome() != null) {
            return planned.outcome();
        }
        if (dryRun) {
            return new CompositionMigrationOutcome(challengeId, CompositionMigrationOutcome.Status.WOULD_MIGRATE,
                    CompositionMigrationReason.MIGRATED, "A dry run would commit the composition on the tests branch",
                    testsSha);
        }
        return write(challenge, provider, courseConfig, testsSha, planned);
    }

    /**
     * Computes the bytes the write would commit, or the outcome that stops the challenge before any write.
     * @param challenge the challenge
     * @param topology the public composition
     * @param evaluation the private evaluation
     * @param currentFiles every file of the tests branch, as it is now
     * @param testsSha the tests commit read
     * @return the files to commit, or the outcome that refuses the challenge
     */
    private PlannedComposition plan(PracticalChallengeEntity challenge, CompositionDocument topology,
            EvaluationDocument evaluation, List<WorkspaceFile> currentFiles, String testsSha) {
        StackTemplateLayout.Layout relocation;
        try {
            relocation = stackHiddenTestsRelocation(challenge, currentFiles);
        } catch (HiddenTestRelocationConflictException conflict) {
            return PlannedComposition.refused(failed(challenge.getId(),
                    CompositionMigrationReason.HIDDEN_TEST_PATH_CONFLICT, conflict.getMessage(), testsSha));
        }
        // Everything below reads the branch as it will be once the hidden tests sit under their component.
        List<WorkspaceFile> branchFiles = laidOut(currentFiles, relocation);
        Map<String, String> roots = rootsOf(topology);
        List<ComponentEvaluation> entries = new ArrayList<>();
        Set<String> covered = new LinkedHashSet<>();
        List<ComponentEvaluation> existing = evaluation.components() == null ? List.of() : evaluation.components();
        for (ComponentEvaluation entry : existing) {
            String root = entry == null ? null : roots.get(entry.componentId());
            if (root == null) {
                return PlannedComposition.refused(failed(challenge.getId(),
                        CompositionMigrationReason.UNMAPPED_COMPONENT,
                        "An evaluation entry names a component the public composition does not declare", testsSha));
            }
            entries.add(new ComponentEvaluation(entry.componentId(), root, entry.hiddenTests()));
            covered.add(entry.componentId());
        }
        for (String selected : evaluation.selectedComponents()) {
            String root = roots.get(selected);
            if (root == null) {
                return PlannedComposition.refused(failed(challenge.getId(),
                        CompositionMigrationReason.UNMAPPED_COMPONENT,
                        "A selected component is not declared by the public composition", testsSha));
            }
            if (!covered.contains(selected)) {
                entries.add(new ComponentEvaluation(selected, root, List.of()));
            }
        }
        List<WorkspaceFile> files = new ArrayList<>();
        List<WorkspaceFile> gradingFiles = gradingFilesOf(branchFiles);
        if (gradingFiles.size() > 1) {
            return PlannedComposition.refused(failed(challenge.getId(),
                    CompositionMigrationReason.GRADING_FILE_AMBIGUOUS,
                    "The tests branch holds the grading file in more than one place", testsSha));
        }
        if (!gradingFiles.isEmpty()) {
            WorkspaceFile grading = gradingFiles.get(0);
            Optional<String> derived;
            try {
                derived = SuiteToComponentDerivation.derive(editorView(branchFiles, grading.path()));
            } catch (GradingSuiteMappingException refused) {
                return PlannedComposition.refused(failed(challenge.getId(), refused.code().name(),
                        refused.getMessage(), testsSha));
            }
            derived.ifPresent(content -> files.add(new WorkspaceFile(grading.path(), content)));
        }
        String currentEvaluation = evaluationFileOf(branchFiles);
        String written = EvaluationDocumentWriter.write(new EvaluationDocument(evaluation.compositionVersion(),
                evaluation.selectedComponents(), entries));
        if (!written.equals(currentEvaluation)) {
            // The file is written where it was read: a template with a prefix keeps its evaluation at its own path.
            files.add(new WorkspaceFile(evaluationPathOf(branchFiles), written));
        }
        files.addAll(relocation.additions());
        if (files.isEmpty() && relocation.deletions().isEmpty()) {
            return PlannedComposition.refused(skipped(challenge.getId(),
                    CompositionMigrationReason.ALREADY_MIGRATED,
                    "The tests branch already carries the derived composition", testsSha));
        }
        CompositionMigrationOutcome guard = guard(challenge, testsSha);
        return guard == null ? new PlannedComposition(files, relocation.deletions(), null)
                : PlannedComposition.refused(guard);
    }

    /**
     * Refuses a challenge whose tests commit somebody already depends on.
     * @param challenge the challenge
     * @param testsSha the current tests commit
     * @return the outcome that skips the challenge, or null when it may move
     */
    private CompositionMigrationOutcome guard(PracticalChallengeEntity challenge, String testsSha) {
        if (pinnedTests.anyAttemptPinnedTo(challenge.getId(), testsSha)) {
            return skipped(challenge.getId(), CompositionMigrationReason.ATTEMPTS_PIN_TESTS,
                    "An attempt was graded with the current tests commit, so moving it would make the attempt look"
                            + " outdated", testsSha);
        }
        if (baselinePinned(challenge, testsSha)) {
            return skipped(challenge.getId(), CompositionMigrationReason.BASELINE_PINNED,
                    "A READY baseline is bound to the current tests commit; re-run it after the migration", testsSha);
        }
        return null;
    }

    private boolean baselinePinned(PracticalChallengeEntity challenge, String testsSha) {
        if (BugFixGrading.isBugFixing(challenge)) {
            return bugFixBaselines.findFirstByChallengeIdAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                    challenge.getId(), testsSha,
                    ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus.READY).isPresent();
        }
        if (RefactoringGrading.isRefactoring(challenge)) {
            String sourceHash = challenge.getRefactoringSourceHash();
            return sourceHash != null
                    ? refactoringBaselines
                            .findFirstByChallengeIdAndSourceHashAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                                    challenge.getId(), sourceHash, testsSha,
                                    ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus.READY).isPresent()
                    : refactoringBaselines
                            .findFirstByChallengeIdAndTemplateCommitShaAndTestsCommitShaAndStatusOrderByRequestedAtDesc(
                                    challenge.getId(), challenge.getVersionCommitSha(), testsSha,
                                    ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineStatus.READY).isPresent();
        }
        return false;
    }

    /**
     * The move of the classic hidden tests of a stack challenge under its backend component. Provisioning used to
     * leave on the tests branch the hidden tests the stack template ships at the classic path, where the Sandbox
     * never copies them into the component, so every attempt ended in an infrastructure error and the publication
     * gate now refuses the template. A challenge without a stack keeps its classic layout.
     * @param challenge the challenge
     * @param branchFiles every file of the tests branch
     * @return the files to add and the paths to remove, empty when nothing moves
     * @throws HiddenTestRelocationConflictException when the component already holds a different file at a path
     */
    private StackTemplateLayout.Layout stackHiddenTestsRelocation(PracticalChallengeEntity challenge,
            List<WorkspaceFile> branchFiles) {
        // The catalog is fetched with the challenge: the language decides which classic folder a stack template uses.
        ProgrammingLanguage language = !isPresent(challenge.getStackId()) ? null
                : challenges.findByIdWithCatalog(challenge.getId()).map(AttemptStackLanguage::ofChallenge).orElse(null);
        return language == null ? new StackTemplateLayout.Layout(List.of(), List.of())
                : StackTemplateLayout.testsBranchHiddenTestsUnderBackendComponent(branchFiles, language);
    }

    private static List<WorkspaceFile> laidOut(List<WorkspaceFile> files, StackTemplateLayout.Layout relocation) {
        if (relocation.isEmpty()) {
            return files;
        }
        Set<String> removed = Set.copyOf(relocation.deletions());
        List<WorkspaceFile> result = new ArrayList<>(files.stream()
                .filter(file -> !removed.contains(file.path())).toList());
        result.addAll(relocation.additions());
        return result;
    }

    private CompositionMigrationOutcome write(PracticalChallengeEntity challenge, GitProviderPort provider,
            GitCourseConfig courseConfig, String testsSha, PlannedComposition planned) {
        TemplateWriteLease lease;
        try {
            lease = writeCoordinator.acquire(challenge.getId(), "composition-migration:" + UUID.randomUUID(),
                    TemplateVersionSource.MIGRATION);
        } catch (TemplateWriteBusyException | TemplateWriteRecoveryException busy) {
            return skipped(challenge.getId(), CompositionMigrationReason.WRITE_IN_FLIGHT,
                    "Another template write holds the challenge; retry later", testsSha);
        }
        TemplateRefMap current = refReader.readBranchRefs(challenge.getId());
        if (!Objects.equals(current.sha(TESTS_REF).orElse(null), testsSha)) {
            failQuietly(challenge.getId(), lease, CompositionMigrationReason.TESTS_REF_MOVED);
            return skipped(challenge.getId(), CompositionMigrationReason.TESTS_REF_MOVED,
                    "The tests branch moved since it was read", current.sha(TESTS_REF).orElse(null));
        }
        writeCoordinator.plan(lease, new TemplateWriteIntent(current, Map.of(TESTS_REF, testsSha),
                List.of(new TemplateRefChange(TESTS_REF, testsSha, null, TemplateRefChangeKind.CONTENT))));
        CommitCommand command = new CommitCommand(TESTS_BRANCH, COMMIT_MESSAGE + challenge.getId(),
                properties.getAuthorName(), properties.getAuthorEmail(), planned.files(), planned.deletions());
        PreparedCommit prepared = provider.prepareCommit(courseConfig, challenge.getRepositoryUrl(), TESTS_BRANCH,
                command);
        writeCoordinator.recordCandidate(lease, TESTS_REF, prepared.commitSha());
        writeCoordinator.renew(lease);
        CommitResult committed;
        try {
            committed = provider.updateRefCas(courseConfig, challenge.getRepositoryUrl(), TESTS_BRANCH, testsSha,
                    prepared.commitSha());
        } catch (RuntimeException failure) {
            return afterFailedRefUpdate(challenge.getId(), lease, testsSha, failure);
        }
        return finish(challenge.getId(), lease, committed);
    }

    private CompositionMigrationOutcome afterFailedRefUpdate(String challengeId, TemplateWriteLease lease,
            String testsSha, RuntimeException failure) {
        String now;
        try {
            now = refReader.readBranchRefs(challengeId).sha(TESTS_REF).orElse(null);
        } catch (RuntimeException unreadable) {
            log.warn("COMPOSITION_MIGRATION_UNKNOWN challengeId={}", challengeId);
            return failed(challengeId, CompositionMigrationReason.WRITE_FAILED,
                    "The ref update failed and the branch map could not be read", testsSha);
        }
        if (!Objects.equals(now, testsSha)) {
            failQuietly(challengeId, lease, CompositionMigrationReason.TESTS_REF_MOVED);
            return skipped(challengeId, CompositionMigrationReason.TESTS_REF_MOVED,
                    "The tests branch moved since it was read", now);
        }
        failQuietly(challengeId, lease, CompositionMigrationReason.WRITE_FAILED);
        log.warn("COMPOSITION_MIGRATION_WRITE_FAILED challengeId={} failure={}", challengeId,
                failure.getClass().getSimpleName());
        return failed(challengeId, CompositionMigrationReason.WRITE_FAILED,
                "The tests commit could not be created", testsSha);
    }

    private CompositionMigrationOutcome finish(String challengeId, TemplateWriteLease lease, CommitResult committed) {
        try {
            TemplateRefMap actual = refReader.readBranchRefs(challengeId);
            writeCoordinator.complete(lease, new TemplateWriteCompletion(actual, false, false));
            log.info("COMPOSITION_MIGRATED challengeId={}", challengeId);
            return new CompositionMigrationOutcome(challengeId, CompositionMigrationOutcome.Status.MIGRATED,
                    CompositionMigrationReason.MIGRATED, null, committed.commitSha());
        } catch (RuntimeException failure) {
            // The branch moved, so the write is not failed: the pending lease is left for the recovery service.
            log.warn("COMPOSITION_MIGRATION_NOT_FINALIZED challengeId={} failure={}", challengeId,
                    failure.getClass().getSimpleName());
            return failed(challengeId, CompositionMigrationReason.READ_MODEL_NOT_FINALIZED,
                    "The tests commit was created but the ledger did not finalize it; recover the pending write",
                    committed.commitSha());
        }
    }

    private void failQuietly(String challengeId, TemplateWriteLease lease, String failureCode) {
        try {
            writeCoordinator.fail(lease, failureCode);
        } catch (RuntimeException unrecoverable) {
            log.warn("COMPOSITION_MIGRATION_FAIL_NOT_RECORDED challengeId={} failure={}", challengeId,
                    unrecoverable.getClass().getSimpleName());
        }
    }

    private static Map<String, String> rootsOf(CompositionDocument topology) {
        Map<String, String> roots = new LinkedHashMap<>();
        if (topology.components() != null) {
            topology.components().stream().filter(Objects::nonNull)
                    .forEach(component -> roots.put(component.id(), component.root()));
        }
        return roots;
    }

    private static List<WorkspaceFile> gradingFilesOf(List<WorkspaceFile> files) {
        return files.stream().filter(file -> file.path() != null && (GRADING_FILE_NAME.equals(normalized(file.path()))
                || normalized(file.path()).endsWith("/" + GRADING_FILE_NAME))).toList();
    }

    private static String evaluationFileOf(List<WorkspaceFile> files) {
        WorkspaceFile evaluation = single(files, EvaluationDocument.PATH);
        return evaluation == null ? null : evaluation.content();
    }

    /**
     * The path the evaluation has on the tests branch, which may sit under a prefix.
     * @param files the files of the branch
     * @return the path of the evaluation, or its canonical path when the branch does not carry one
     */
    private static String evaluationPathOf(List<WorkspaceFile> files) {
        WorkspaceFile evaluation = single(files, EvaluationDocument.PATH);
        return evaluation == null ? EvaluationDocument.PATH : evaluation.path();
    }

    private static List<WorkspaceFile> editorView(List<WorkspaceFile> files, String gradingPath) {
        return files.stream().filter(file -> file.path() != null)
                .map(file -> new WorkspaceFile(viewPath(normalized(file.path()), gradingPath), file.content()))
                .toList();
    }

    /**
     * The path a file has in the canonical layout the derivation reads. The grading file takes its canonical name
     * whatever its real path is (a legacy one at the root), and every other file drops any prefix before
     * {@code tests/}, because the derivation only knows the canonical names.
     * @param path the path of the file on the tests branch
     * @param gradingPath the real path of the grading file on that branch
     * @return the canonical path
     */
    private static String viewPath(String path, String gradingPath) {
        if (path.equals(gradingPath)) {
            return SuiteToComponentDerivation.GRADING_PATH;
        }
        return canonicalLayout(path);
    }

    /**
     * The path a file has in the canonical layout the derivation reads: a template may keep its files under a
     * prefix ({@code template/tests/...}), and the derivation only knows {@code tests/...}.
     * @param path the path of the file on the tests branch
     * @return the path without the prefix before {@code tests/}, or the same path
     */
    private static String canonicalLayout(String path) {
        int tests = path.indexOf("/tests/");
        return tests >= 0 ? path.substring(tests + 1) : path;
    }

    private static WorkspaceFile single(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> file.path() != null && (normalized(file.path()).equals(path)
                || normalized(file.path()).endsWith("/" + path))).findFirst().orElse(null);
    }

    private static String normalized(String path) {
        return path.replace('\\', '/');
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static CompositionMigrationOutcome skipped(String challengeId, String reason, String detail,
            String testsSha) {
        return new CompositionMigrationOutcome(challengeId, CompositionMigrationOutcome.Status.SKIPPED, reason, detail,
                testsSha);
    }

    private static CompositionMigrationOutcome failed(String challengeId, String reason, String detail,
            String testsSha) {
        return new CompositionMigrationOutcome(challengeId, CompositionMigrationOutcome.Status.FAILED, reason, detail,
                testsSha);
    }

    /**
     * The bytes a write would commit.
     * @param files the files to commit, empty when the challenge is refused
     * @param deletions the paths to remove, the classic hidden tests a stack challenge moves under its component
     * @param outcome the outcome that refuses the challenge, null when there is something to commit
     */
    private record PlannedComposition(List<WorkspaceFile> files, List<String> deletions,
            CompositionMigrationOutcome outcome) {

        /**
         * Refuses the challenge with an outcome and no file.
         * @param outcome the outcome
         * @return the refusal
         */
        static PlannedComposition refused(CompositionMigrationOutcome outcome) {
            return new PlannedComposition(List.of(), List.of(), outcome);
        }
    }
}

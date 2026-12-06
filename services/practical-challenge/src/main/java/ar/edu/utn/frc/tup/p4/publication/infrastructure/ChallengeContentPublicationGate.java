package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationContentGate;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringGrading;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.Set;

/**
 * Refuses to publish content the student cannot solve. The required files come from the same completeness rule the
 * editor uses, applied to the exact commits that would be frozen, so the refusal lists every missing file by path
 * (for a refactoring challenge, {@code tests/refactoring.yml} among them).
 */
@SuppressWarnings("PMD.CommentSize")
public final class ChallengeContentPublicationGate implements PublicationContentGate {

    /** Code of a required file that is absent or empty. */
    static final String CONTENT_MISSING = "TEMPLATE_CONTENT_MISSING";

    /** Code of an empty statement. */
    static final String STATEMENT_EMPTY = "STATEMENT_EMPTY";

    /** Code of a baseline that is not validated for the current commits. */
    static final String BASELINE_NOT_READY = "BASELINE_NOT_READY";

    /** Code of a template identical to its starter. */
    static final String STARTER_UNCHANGED = "TEMPLATE_UNCHANGED_FROM_STARTER";

    /** Code of a main commit that is not certified free of private files, so no student repository may come from it. */
    static final String TEMPLATE_NOT_CERTIFIED = "TEMPLATE_NOT_CERTIFIED";

    /** Code of the refusal of a pool base that still has live variants, which publications do not cover. */
    static final String POOL_VARIANTS_NOT_PUBLISHABLE = "POOL_VARIANTS_NOT_PUBLISHABLE";
    /** Code of hidden tests that are still the placeholder the starter ships, whatever else changed. */
    static final String HIDDEN_TESTS_UNCHANGED = "TEMPLATE_HIDDEN_TESTS_UNCHANGED";

    /** Folder of the private branch in the template file listing. */
    private static final String TESTS_PREFIX = "tests/";

    /** Grading configuration of the private branch; it is configuration, not a test. */
    private static final String GRADING_CONFIG = "tests/grading.yml";

    /** Private reference solution; it is never a test. */
    private static final String REFERENCE_PREFIX = "tests/reference/";

    /** Extensions of the hidden test sources of every supported stack: Java, C#, TypeScript, JavaScript, Python, SQL. */
    private static final Set<String> TEST_SOURCE_EXTENSIONS = Set.of(".java", ".cs", ".ts", ".js", ".py", ".sql");

    /** Logger of the gate. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeContentPublicationGate.class);

    /** Code of a starter that could not be read. */
    static final String STARTER_UNVERIFIED = "TEMPLATE_STARTER_UNVERIFIED";

    /** Files the platform writes on top of the starter. */
    private static final Set<String> PLATFORM_FILES = Set.of(CompositionDocument.PATH, EvaluationDocument.PATH);

    /** Git's zero sha, the value of an absent tests branch in the evidence. */
    private static final String ZERO_SHA = "0".repeat(40);

    /** The persisted challenges. */
    private final PracticalChallengeJpaRepository challenges;

    /** Applies the completeness rule to exact commits. */
    private final WorkspaceService workspace;

    /** Reads the starter template a new challenge is generated from. */
    private final TemplateSnapshotService snapshots;

    /** Baselines of bug-fixing challenges, absent when the feature is not wired. */
    private final ObjectProvider<BugFixBaselineService> bugFixBaselines;

    /** Baselines of refactoring challenges, absent when the feature is not wired. */
    private final ObjectProvider<RefactoringBaselineService> refactoringBaselines;

    /**
     * Creates the gate.
     * @param challengeRepository the persisted challenges
     * @param workspaceService applies the completeness rule to exact commits
     * @param snapshotService reads the starter template a new challenge is generated from
     * @param bugFix baselines of bug-fixing challenges
     * @param refactoring baselines of refactoring challenges
     */
    public ChallengeContentPublicationGate(PracticalChallengeJpaRepository challengeRepository,
            WorkspaceService workspaceService, TemplateSnapshotService snapshotService,
            ObjectProvider<BugFixBaselineService> bugFix, ObjectProvider<RefactoringBaselineService> refactoring) {
        this.challenges = challengeRepository;
        this.workspace = workspaceService;
        this.snapshots = snapshotService;
        this.bugFixBaselines = bugFix;
        this.refactoringBaselines = refactoring;
    }

    @Override
    public List<PublicationDiagnostic> problems(String challengeId, PublicationEvidence evidence,
            List<WorkspaceFile> files) {
        PracticalChallengeEntity challenge = challenges.findByIdWithCatalog(challengeId)
                .orElseThrow(() -> new IllegalStateException("The challenge disappeared during the freeze"));
        // The evidence carries git's zero sha for an absent tests branch; the completeness rule wants null.
        String testsSha = ZERO_SHA.equals(evidence.testsSha()) ? null : evidence.testsSha();
        List<PublicationDiagnostic> problems = new ArrayList<>(
                workspace.missingContentAt(challenge, evidence.mainSha(), testsSha).stream()
                        .map(path -> new PublicationDiagnostic(CONTENT_MISSING, null,
                                "Required file is missing or empty: " + path))
                        .toList());
        problems.addAll(poolProblems(challenge));
        problems.addAll(certificationProblems(challenge, evidence.mainSha()));
        problems.addAll(solvabilityProblems(challenge));
        problems.addAll(starterProblems(challenge, files));
        problems.addAll(HiddenTestsLayoutCheck.problems(files));
        return List.copyOf(problems);
    }

    /**
     * Refuses a pool base that still has live variants. A publication freezes the content of the base only, and
     * attempts of a published challenge start from the commits of its revision, which do not exist for a variant: a
     * variant drawn for a published challenge would have no revision to start from, and a retest of the base would
     * not reach its attempts. Until publications cover pools, a published challenge has no variants.
     * @param challenge the challenge being published
     * @return the diagnostic, empty when the challenge has no live variant
     */
    private List<PublicationDiagnostic> poolProblems(PracticalChallengeEntity challenge) {
        long variants = challenges.findPoolRows(challenge.motorChallengeId(), challenge.getOrganizationId()).stream()
                .filter(row -> !row.getId().equals(challenge.getId())).count();
        if (variants == 0) {
            return List.of();
        }
        return List.of(new PublicationDiagnostic(POOL_VARIANTS_NOT_PUBLISHABLE, null,
                "The challenge has " + variants + " pool variant(s) and pools cannot be published yet. Remove its "
                        + "variants to publish it."));
    }

    /**
     * Requires the main commit being frozen to be certified free of private files. A published challenge can be
     * edited, so its attempts start from the commit of their revision rather than from the current one; only a
     * commit that was certified when it was frozen may become a student repository. A commit that is current but
     * not certified yet (the post-save certification is still running) is certified now.
     * @param challenge the challenge being published
     * @param mainSha the main commit that would be frozen
     * @return the diagnostic, empty when the commit is certified
     */
    private List<PublicationDiagnostic> certificationProblems(PracticalChallengeEntity challenge, String mainSha) {
        if (Objects.equals(challenge.getSanitizedTemplateCommitSha(), mainSha)) {
            return List.of();
        }
        if (Objects.equals(challenge.getVersionCommitSha(), mainSha)
                && workspace.certifyCurrentVersionOnDemand(challenge.getId())) {
            return List.of();
        }
        return List.of(new PublicationDiagnostic(TEMPLATE_NOT_CERTIFIED, null,
                "The template is not certified free of private files yet. Wait for the save to finish and publish "
                        + "again."));
    }

    /**
     * A template identical to the starter it was generated from leaves nothing to solve: the student would pass or
     * fail the starter unchanged. The composition and evaluation documents are written by the platform on top of
     * the starter, so they do not count as authoring.
     * @param challenge the challenge being published
     * @param files the template files that would be frozen
     * @return the diagnostics, empty when the template differs from its starter or the starter is unknown
     */
    private List<PublicationDiagnostic> starterProblems(PracticalChallengeEntity challenge,
            List<WorkspaceFile> files) {
        ChallengeType type = challenge.getChallengeType() == null ? null
                : PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId()).orElse(null);
        if (type == null) {
            return List.of();
        }
        TemplateSnapshot starter;
        try {
            starter = snapshots.snapshotForChallengeType(type, challenge.getChallengeType(),
                    AttemptStackLanguage.ofChallenge(challenge), challenge.getOrganizationId());
        } catch (TemplateSnapshotNotFoundException noStarter) {
            return List.of();
        } catch (RuntimeException unreadable) {
            return List.of(new PublicationDiagnostic(STARTER_UNVERIFIED, null,
                    "The starter template could not be read to check that the template was changed."));
        }
        Map<String, String> authored = new HashMap<>();
        files.stream().filter(file -> file.path() != null && !PLATFORM_FILES.contains(file.path()))
                .forEach(file -> authored.put(file.path(), file.content()));
        Map<String, String> base = new HashMap<>();
        starter.files().stream().filter(file -> file.path() != null && !PLATFORM_FILES.contains(file.path()))
                .forEach(file -> base.put(file.path(), file.content()));
        if (!base.isEmpty() && authored.equals(base)) {
            return List.of(new PublicationDiagnostic(STARTER_UNCHANGED, null,
                    "The template is identical to the starter; change the code and tests before publishing."));
        }
        if (hiddenTestsAreStarterPlaceholder(authored, base)) {
            return List.of(new PublicationDiagnostic(HIDDEN_TESTS_UNCHANGED, null,
                    "The hidden tests are still the placeholder of the starter template and pass without any "
                            + "solution; write tests that check the statement before publishing."));
        }
        return List.of();
    }

    /**
     * The hidden tests of a starter are a placeholder the professor has to replace: they pass whatever the student
     * submits, so a challenge that keeps them grades every attempt as correct. They count as untouched only when the
     * starter ships some, every one is still byte-identical and the professor added no other test file; any added,
     * edited or removed hidden test file means the professor has authored the suite.
     * @param authored the authored template files, without the platform's own
     * @param base the starter template files, without the platform's own
     * @return whether the only hidden tests are the starter's untouched ones
     */
    private static boolean hiddenTestsAreStarterPlaceholder(Map<String, String> authored, Map<String, String> base) {
        Map<String, String> starterTests = hiddenTests(base);
        if (starterTests.isEmpty()) {
            boolean remapped = base.keySet().stream()
                    .anyMatch(path -> !path.startsWith(TESTS_PREFIX) && path.contains("/" + TESTS_PREFIX));
            if (remapped) {
                LOGGER.warn("Placeholder hidden-tests check skipped: the starter has files under a remapped "
                        + "'.../tests/' path but none under '{}'", TESTS_PREFIX);
            }
            return false;
        }
        return starterTests.equals(hiddenTests(authored));
    }

    /**
     * The hidden test files of a template: the files under {@code tests/} whose extension is a test source of a
     * supported stack. It is an allowlist on purpose: the private reference solution ({@code tests/reference/**}),
     * the grading and policy files and every build or runner configuration of the private branch ({@code pom.xml},
     * {@code HiddenTests.csproj}, {@code packages.lock.json}, {@code jest.config.js} and any other
     * {@code *.config.*} runner file, {@code pytest.ini}, {@code requirements.txt}, ...) are not tests,
     * so editing only them does not mean the professor wrote the suite.
     * @param files the template files by path
     * @return the hidden test sources by path
     */
    private static Map<String, String> hiddenTests(Map<String, String> files) {
        Map<String, String> tests = new HashMap<>();
        files.forEach((path, content) -> {
            if (isHiddenTestSource(path)) {
                tests.put(path, content);
            }
        });
        return tests;
    }

    private static boolean isHiddenTestSource(String path) {
        if (!path.startsWith(TESTS_PREFIX) || path.startsWith(REFERENCE_PREFIX) || GRADING_CONFIG.equals(path)) {
            return false;
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.lastIndexOf('.');
        // A runner configuration (jest.config.js, vitest.config.ts, ...) has a test-source extension but is not a test.
        return dot > 0 && !name.contains(".config.") && TEST_SOURCE_EXTENSIONS.contains(name.substring(dot));
    }

    /**
     * A bug-fixing or refactoring challenge is startable only with a statement and a baseline validated for its
     * current commits; without them every attempt is refused with a baseline-not-ready conflict.
     * @param challenge the challenge being published
     * @return the diagnostics, empty for any other challenge type
     */
    private List<PublicationDiagnostic> solvabilityProblems(PracticalChallengeEntity challenge) {
        boolean bugFixing = BugFixGrading.isBugFixing(challenge);
        boolean refactoring = RefactoringGrading.isRefactoring(challenge);
        if (!bugFixing && !refactoring) {
            return List.of();
        }
        List<PublicationDiagnostic> problems = new ArrayList<>();
        if (challenge.getStatement() == null || challenge.getStatement().isBlank()) {
            problems.add(new PublicationDiagnostic(STATEMENT_EMPTY, null,
                    "The challenge has no statement; write what the student has to do."));
        }
        if (!baselineReady(challenge, bugFixing)) {
            problems.add(new PublicationDiagnostic(BASELINE_NOT_READY, null,
                    "The baseline has not been validated for the current template; wait for the validation to "
                            + "finish or fix the reported errors."));
        }
        return problems;
    }

    private boolean baselineReady(PracticalChallengeEntity challenge, boolean bugFixing) {
        if (bugFixing) {
            BugFixBaselineService service = bugFixBaselines.getIfAvailable();
            return service != null && service.isReady(challenge);
        }
        RefactoringBaselineService service = refactoringBaselines.getIfAvailable();
        return service != null && service.isReady(challenge);
    }
}

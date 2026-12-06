package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A composed Java draft (Java {@code api} plus TypeScript {@code web}) is judged against its evaluation before a
 * preview is dispatched, the same way for an optional preview and for the preview a save runs.
 */
class BugFixPreviewComponentAssignmentTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String OWNER = "professor-1";
    private static final String JAVA_HIDDEN =
            "tests/components/api/src/test/java/ar/edu/utn/hidden/GeneratedBugFixTest.java";
    private static final String WEB_HIDDEN = "tests/components/web/tests/hidden/price.test.ts";
    private static final String BOTH = "[\"api\", \"web\"]";

    private static final String COMPOSITION = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
               "mode": "CONSOLE", "root": ".", "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": []},
              {"id": "web", "technology_id": "typescript", "runtime_ref": "node", "function": "FRONTEND",
               "mode": "BROWSER_DEV_SERVER", "root": "frontend",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "typescript-frontend"}]}
            """;

    private static final String GRADING = """
            schemaVersion: 1
            profile: java21-junit
            suites:
              - id: backend
                points: 50
                select: { classes: [ar.edu.utn.hidden.GeneratedBugFixTest] }
              - id: frontend
                points: 50
                select: { classes: [tests/hidden/price.test.ts] }
            """;

    private final BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final DraftGradingValidator gradingValidator = mock(DraftGradingValidator.class);
    private BugFixPreviewService service;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ObjectProvider<BugFixPreviewRunner> runners = mock(ObjectProvider.class);
        TeachingMembershipPort membership = mock(TeachingMembershipPort.class);
        service = new BugFixPreviewService(previews, challenges, runners, mock(ApplicationEventPublisher.class),
                new ObjectMapper(), mock(PlatformTransactionManager.class), gradingValidator,
                new ChallengeAccessPolicy(new RequestTeachingMemberships(membership)));
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder().id("java-io-v1").language(language).build();
        when(challenges.findByIdWithType(CHALLENGE_ID)).thenReturn(Optional.of(PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).organizationId(UUID.randomUUID()).userCreatorId(OWNER)
                .repositoryUrl("https://github.com/org/challenge-1").courseId("course-1")
                .versionCommitSha("a".repeat(40)).testsVersionCommitSha("b".repeat(40))
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-v1").profile(profile).build())
                .build()));
        when(previews.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static String evaluation(String selected) {
        return "{\"composition_version\": 2, \"selected_components\": " + selected + ", \"components\": ["
                + "{\"component_id\": \"api\", \"source_root\": \".\", \"hidden_tests\": []},"
                + "{\"component_id\": \"web\", \"source_root\": \"frontend\", \"hidden_tests\": []}]}";
    }

    /** A composed draft; a null composition or evaluation leaves that file out. */
    private static List<WorkspaceFile> draft(String composition, String evaluation, String grading,
            boolean javaTest, boolean webTest) {
        List<WorkspaceFile> files = new ArrayList<>(List.of(
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "package ar.edu.utn; class Main {}"),
                new WorkspaceFile("frontend/src/main.ts", "export const total = 1;"),
                new WorkspaceFile("tests/grading.yml", grading)));
        if (composition != null) {
            files.add(new WorkspaceFile(".tpi/composition.json", composition));
        }
        if (evaluation != null) {
            files.add(new WorkspaceFile("tests/composition-evaluation.json", evaluation));
        }
        if (javaTest) {
            files.add(new WorkspaceFile(JAVA_HIDDEN, "package ar.edu.utn.hidden; class GeneratedBugFixTest {}"));
        }
        if (webTest) {
            files.add(new WorkspaceFile(WEB_HIDDEN, "import { it } from 'vitest';"));
        }
        return files;
    }

    /**
     * Adds a private test the classic Java tree holds, so a draft whose evaluation selects nothing it can read is
     * still complete and the refusal under test is the suite assignment, not the missing content.
     */
    private static List<WorkspaceFile> complete(List<WorkspaceFile> files) {
        List<WorkspaceFile> completed = new ArrayList<>(files);
        completed.add(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/ExampleTest.java",
                "package ar.edu.utn.hidden; class ExampleTest {}"));
        return completed;
    }

    private void expectRefusal(List<WorkspaceFile> files, HttpStatus status, PracticalErrorCode code) {
        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null))
                .isInstanceOfSatisfying(BugFixBaselineException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(code);
                    assertThat(failure.getStatus()).isEqualTo(status);
                });
        // The save runs the very same request, bound to its operation.
        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, "save-1",
                "d".repeat(64)))
                .isInstanceOfSatisfying(BugFixBaselineException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo(code));
        verify(previews, never()).save(any());
    }

    @Test
    void aComposedDraftWithEverySuiteInASelectedComponentIsDispatched() {
        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER,
                draft(COMPOSITION, evaluation(BOTH), GRADING, true, true), PreviewTestSource.DRAFT, null);

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
    }

    /**
     * Issue #656: the Sandbox reads a Vitest suite of the frontend with its own syntax only when
     * {@code suite_to_component} names it, so the draft is validated with the map the save writes, not as sent.
     */
    @Test
    void theSandboxValidatesTheGradingFileWithTheMapTheSaveWrites() {
        service.request(CHALLENGE_ID, OWNER, draft(COMPOSITION, evaluation(BOTH), GRADING, true, true),
                PreviewTestSource.DRAFT, null);

        verify(gradingValidator).validate(org.mockito.ArgumentMatchers.argThat((String sent) ->
                sent.startsWith(GRADING) && sent.endsWith("suite_to_component:\n  backend: api\n  frontend: web\n")),
                any());
    }

    /** The same rule for the Java + JavaScript type: only the technology and the extension of the Vitest file change. */
    @Test
    void aJavaScriptFrontendIsValidatedWithTheMapToo() {
        List<WorkspaceFile> files = draft(COMPOSITION.replace("\"typescript\"", "\"javascript\"")
                .replace("typescript-frontend", "javascript-frontend"), evaluation(BOTH),
                GRADING.replace("price.test.ts", "price.test.js"), true, false);
        files.add(new WorkspaceFile(WEB_HIDDEN.replace(".ts", ".js"), "import { it } from 'vitest';"));

        service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null);

        verify(gradingValidator).validate(org.mockito.ArgumentMatchers.argThat((String sent) ->
                sent.contains("tests/hidden/price.test.js")
                        && sent.endsWith("suite_to_component:\n  backend: api\n  frontend: web\n")),
                any());
    }

    @Test
    void aGradingFileWhoseMapIsAlreadyRightIsValidatedAsSent() {
        String mapped = GRADING + "suite_to_component:\n  backend: api\n  frontend: web\n";

        service.request(CHALLENGE_ID, OWNER, draft(COMPOSITION, evaluation(BOTH), mapped, true, true),
                PreviewTestSource.DRAFT, null);

        verify(gradingValidator).validate(org.mockito.ArgumentMatchers.eq(mapped), any());
    }

    /**
     * Second review of PR #658: a stale map written in a shape the derivation cannot rewrite safely is refused before
     * anything is validated or retained, instead of letting the raw text run.
     */
    @Test
    void aMapThatCannotBeRewrittenSafelyIsRefusedInsteadOfRunningTheRawFile() {
        String unwritable = "suite_to_component: { backend: web,\n}\n" + GRADING;

        expectRefusal(draft(COMPOSITION, evaluation(BOTH), unwritable, true, true), HttpStatus.UNPROCESSABLE_ENTITY,
                PracticalErrorCode.PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE);
        verify(gradingValidator, never()).validate(any(), any());
    }

    /**
     * Issue #656, review of PR #658: the Sandbox runs the retained files and refuses a composition whose grading file
     * lacks the map ({@code COMPOSITION_INCOMPLETE}), so what runs must be exactly the grading file that was validated,
     * whether the editor sent no map or a stale one.
     */
    @Test
    void theRetainedAndPublishedTestsCarryTheValidatedGradingFile() throws Exception {
        String expected = GRADING + "suite_to_component:\n  backend: api\n  frontend: web\n";
        String stale = GRADING + "suite_to_component:\n  backend: api\n  removed: web\n";
        for (String sent : List.of(GRADING, stale)) {
            org.mockito.Mockito.clearInvocations(previews, gradingValidator);
            List<WorkspaceFile> files = draft(COMPOSITION, evaluation(BOTH), sent, true, true);

            service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null);

            org.mockito.ArgumentCaptor<ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity> saved =
                    org.mockito.ArgumentCaptor.forClass(
                            ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity.class);
            verify(previews).save(saved.capture());
            verify(gradingValidator).validate(org.mockito.ArgumentMatchers.eq(expected), any());
            List<WorkspaceFile> retained = new ObjectMapper().readValue(saved.getValue().getSourceFiles(),
                    new com.fasterxml.jackson.core.type.TypeReference<List<WorkspaceFile>>() { });
            // What publishDraft commits to the tests snapshot the Sandbox reads.
            List<WorkspaceFile> published = ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot.of(retained)
                    .privateTests();
            assertThat(published).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                    .extracting(WorkspaceFile::content).containsExactly(expected);
            // Only the grading file changes, and the preview stays bound to the draft as the editor sent it.
            assertThat(retained).hasSameSizeAs(files);
            assertThat(retained).filteredOn(file -> !"tests/grading.yml".equals(file.path()))
                    .containsExactlyElementsOf(files.stream()
                            .filter(file -> !"tests/grading.yml".equals(file.path())).toList());
            assertThat(saved.getValue().getSnapshotDigest())
                    .isEqualTo(ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot.digestOf(files));
        }
    }

    @Test
    void aSuiteOfADeselectedComponentIsRefusedAsSupportComponent() {
        expectRefusal(draft(COMPOSITION, evaluation("[\"api\"]"), GRADING, true, true),
                HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT);
    }

    @Test
    void theRefusalNamesTheSuiteAndTheFolder() {
        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER,
                draft(COMPOSITION, evaluation("[\"api\"]"), GRADING, true, true), PreviewTestSource.DRAFT, null))
                .hasMessageContaining("'frontend'").hasMessageContaining("tests/components/web/");
    }

    @Test
    void everySuiteUnmatchedIsRefusedAsWithoutComponent() {
        String grading = GRADING.replace("ar.edu.utn.hidden.GeneratedBugFixTest", "no.Such")
                .replace("tests/hidden/price.test.ts", "nope.test.ts");

        expectRefusal(draft(COMPOSITION, evaluation(BOTH), grading, true, true),
                HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT);
    }

    @Test
    void oneUnmatchedSuiteAmongValidOnesIsRefused() {
        String grading = GRADING.replace("tests/hidden/price.test.ts", "nope.test.ts");

        expectRefusal(draft(COMPOSITION, evaluation(BOTH), grading, true, true),
                HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT);
    }

    @Test
    void aSuiteSpanningTwoComponentsIsRefused() {
        String grading = GRADING.replace("[ar.edu.utn.hidden.GeneratedBugFixTest]",
                "[ar.edu.utn.hidden.GeneratedBugFixTest, tests/hidden/price.test.ts]");

        expectRefusal(draft(COMPOSITION, evaluation(BOTH), grading, true, true),
                HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS);
    }

    @Test
    void anIncompleteDraftIsToldWhatIsMissingBeforeItsSuitesAreJudged() {
        // The suites select hidden tests that are not written yet: the actionable refusal is the missing content,
        // not a suite outside every component.
        expectRefusal(draft(COMPOSITION, evaluation(BOTH), GRADING, false, false),
                HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE);
    }

    @Test
    void anEmptySelectionIsRefused() {
        expectRefusal(complete(draft(COMPOSITION, evaluation("[]"), GRADING, false, true)),
                HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT);
    }

    @Test
    void aMalformedEvaluationWithACompositionIsRefused() {
        expectRefusal(complete(draft(COMPOSITION, "{ not json", GRADING, false, true)),
                HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT);
    }

    // A version 1 composition without an evaluation file is graded implicitly through its root project
    // (ImplicitEvaluation), so its suites are not assigned to components.
    @Test
    void aCompositionWithoutEvaluationIsGradedImplicitly() {
        List<WorkspaceFile> implicit = List.of(
                new WorkspaceFile(".tpi/composition.json", COMPOSITION),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java",
                        "class MainHiddenTest {}"),
                new WorkspaceFile("tests/grading.yml", GRADING.replace("GeneratedBugFixTest", "MainHiddenTest")));

        assertThatCode(() -> SuiteToComponentDerivation.requireAssignedToSelected(implicit))
                .doesNotThrowAnyException();
    }

    @Test
    void aLegacyDraftWithoutCompositionStillDispatches() {
        List<WorkspaceFile> legacy = List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java",
                        "class MainHiddenTest {}"),
                new WorkspaceFile("tests/grading.yml", GRADING.replace("GeneratedBugFixTest", "MainHiddenTest")));

        BugFixPreviewView view = service.request(CHALLENGE_ID, OWNER, legacy, PreviewTestSource.DRAFT, null);

        assertThat(view.getStatus()).isEqualTo(BugFixPreviewStatus.PENDING);
    }

    @Test
    void privateTestsOfAnUnselectedComponentGetTheirOwnCodeNamingIt() {
        List<WorkspaceFile> files = draft(COMPOSITION, evaluation("[\"web\"]"), GRADING, true, true);

        expectRefusal(files, HttpStatus.BAD_REQUEST,
                PracticalErrorCode.PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT);
        assertThatThrownBy(() -> service.request(CHALLENGE_ID, OWNER, files, PreviewTestSource.DRAFT, null))
                .hasMessageContaining("component 'api'")
                .isInstanceOfSatisfying(BugFixBaselineException.class, failure ->
                        assertThat(failure.getParams()).containsEntry("component", "api")
                                .containsEntry("components", List.of("api")));
    }

    @Test
    void aTestInAFolderTheCompositionDoesNotDeclareIsStillMisplaced() {
        List<WorkspaceFile> files = draft(COMPOSITION, evaluation(BOTH), GRADING, true, true);
        files.add(new WorkspaceFile("tests/components/ghost/src/test/java/GhostTest.java", "class GhostTest {}"));

        expectRefusal(files, HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED);
    }
}

package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The content a challenge would publish must be complete, and the refusal must name what is missing. */
class ChallengeContentPublicationGateTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);

    private final PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
    private final WorkspaceService workspace = mock(WorkspaceService.class);
    private final PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
    private final BugFixBaselineService bugFixBaselines = mock(BugFixBaselineService.class);
    private final RefactoringBaselineService refactoringBaselines = mock(RefactoringBaselineService.class);
    private final TemplateSnapshotService snapshots = mock(TemplateSnapshotService.class);
    private ChallengeContentPublicationGate gate;

    @BeforeEach
    void setUp() {
        when(challenges.findByIdWithCatalog("c1")).thenReturn(Optional.of(challenge));
        org.mockito.Mockito.lenient().when(challenge.getSanitizedTemplateCommitSha()).thenReturn(MAIN);
        gate = new ChallengeContentPublicationGate(challenges, workspace, snapshots, provider(bugFixBaselines),
                provider(refactoringBaselines));
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T bean) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(bean);
        return provider;
    }

    private static PublicationEvidence evidence(String testsSha) {
        return new PublicationEvidence(MAIN, testsSha, UUID.randomUUID(), "1".repeat(64), "2".repeat(64),
                "3".repeat(64), true, List.of());
    }

    @Test
    void aPoolBaseWithALiveVariantIsNotPublishedAndOneWithoutVariantsIs() {
        UUID organization = UUID.randomUUID();
        PracticalChallengeEntity variant = mock(PracticalChallengeEntity.class);
        when(challenge.getId()).thenReturn("c1");
        when(challenge.motorChallengeId()).thenReturn("c1");
        when(challenge.getOrganizationId()).thenReturn(organization);
        when(variant.getId()).thenReturn("v1");
        when(challenges.findPoolRows("c1", organization)).thenReturn(List.of(challenge, variant));

        List<PublicationDiagnostic> refused = gate.problems("c1", evidence(TESTS), List.of());

        assertThat(refused).extracting(PublicationDiagnostic::code).containsOnly("POOL_VARIANTS_NOT_PUBLISHABLE");
        assertThat(refused.get(0).message()).contains("1 pool variant(s)");

        when(challenges.findPoolRows("c1", organization)).thenReturn(List.of(challenge));
        assertThat(gate.problems("c1", evidence(TESTS), List.of())).isEmpty();
    }

    @Test
    void everyMissingFileIsListedByPathIncludingTheRefactoringPolicy() {
        when(workspace.missingContentAt(challenge, MAIN, TESTS))
                .thenReturn(List.of("src/index.js", "tests/refactoring.yml"));

        List<PublicationDiagnostic> problems = gate.problems("c1", evidence(TESTS), List.of());

        assertThat(problems).extracting(PublicationDiagnostic::code)
                .containsOnly("TEMPLATE_CONTENT_MISSING");
        assertThat(problems).extracting(PublicationDiagnostic::message)
                .containsExactly("Required file is missing or empty: src/index.js",
                        "Required file is missing or empty: tests/refactoring.yml");
    }

    @Test
    void anAbsentTestsBranchIsAskedAsNullInsteadOfTheZeroSha() {
        when(workspace.missingContentAt(challenge, MAIN, null)).thenReturn(List.of("tests/grading.yml"));

        assertThat(gate.problems("c1", evidence("0".repeat(40)), List.of())).hasSize(1);
        org.mockito.Mockito.verify(workspace).missingContentAt(org.mockito.ArgumentMatchers.eq(challenge),
                org.mockito.ArgumentMatchers.eq(MAIN), isNull());
    }

    @Test
    void completeContentHasNoProblems() {
        when(workspace.missingContentAt(challenge, MAIN, TESTS)).thenReturn(List.of());

        assertThat(gate.problems("c1", evidence(TESTS), List.of())).isEmpty();
    }

    private void typed(String typeId, String statement) {
        ChallengeTypeEntity catalog = mock(ChallengeTypeEntity.class);
        when(catalog.getId()).thenReturn(typeId);
        when(challenge.getChallengeType()).thenReturn(catalog);
        when(challenge.getStatement()).thenReturn(statement);
        when(workspace.missingContentAt(challenge, MAIN, TESTS)).thenReturn(List.of());
        doThrow(new TemplateSnapshotNotFoundException("no starter")).when(snapshots)
                .snapshotForChallengeType(any(), any(), any(), any());
    }

    private void starter(WorkspaceFile... files) {
        doReturn(new TemplateSnapshot("s", "base", "t", List.of(files))).when(snapshots)
                .snapshotForChallengeType(any(), any(), any(), any());
    }

    @Test
    void aBugFixChallengeWithAnEmptyStatementAndNoValidatedBaselineIsRefusedWithBothReasons() {
        typed("java-bug-fixing-v1", "  ");
        when(bugFixBaselines.isReady(challenge)).thenReturn(false);

        assertThat(gate.problems("c1", evidence(TESTS), List.of())).extracting(PublicationDiagnostic::code)
                .containsExactly("STATEMENT_EMPTY", "BASELINE_NOT_READY");
    }

    @Test
    void aRefactoringChallengeWithoutAValidatedBaselineIsRefused() {
        typed("java-refactoring-v1", "Extract the duplicated pricing code.");
        when(refactoringBaselines.isReady(challenge)).thenReturn(false);

        assertThat(gate.problems("c1", evidence(TESTS), List.of())).extracting(PublicationDiagnostic::code)
                .containsExactly("BASELINE_NOT_READY");
    }

    @Test
    void aBugFixChallengeWithStatementAndReadyBaselineIsAccepted() {
        typed("java-bug-fixing-v1", "Fix the discount rounding.");
        when(bugFixBaselines.isReady(challenge)).thenReturn(true);

        assertThat(gate.problems("c1", evidence(TESTS), List.of())).isEmpty();
    }

    @Test
    void aTemplateIdenticalToTheStarterIsRefusedIgnoringTheFilesThePlatformAdds() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"));

        List<PublicationDiagnostic> problems = gate.problems("c1", evidence(TESTS),
                List.of(new WorkspaceFile("src/Main.java", "class Main {}"),
                        new WorkspaceFile(".tpi/composition.json", "{}"),
                        new WorkspaceFile("tests/composition-evaluation.json", "{}")));

        assertThat(problems).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_UNCHANGED_FROM_STARTER");
    }

    @Test
    void aTemplateTheProfessorChangedIsNotTheStarter() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"));

        assertThat(gate.problems("c1", evidence(TESTS), List.of(
                new WorkspaceFile("src/Main.java", "class Main { int sum(int a, int b) { return 0; } }"))))
                .isEmpty();
    }

    private static final String PLACEHOLDER_PATH = "tests/src/test/java/ar/edu/utn/hidden/MainTest.java";
    /** The placeholder suite of the base template: a compilable class, as the syntax gate requires. */
    private static final String PLACEHOLDER = hiddenTest("assertEquals(4, 2 + 2);");

    private static String hiddenTest(String assertion) {
        return String.join(System.lineSeparator(),
                "package ar.edu.utn.hidden;",
                "",
                "import org.junit.jupiter.api.Test;",
                "",
                "import static org.junit.jupiter.api.Assertions.assertEquals;",
                "",
                "class MainTest {",
                "",
                "    @Test",
                "    void placeholder() {",
                "        " + assertion,
                "    }",
                "}",
                "");
    }

    @Test
    void changedCodeWithTheStarterPlaceholderTestsIsRefused() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile("tests/grading.yml", "a: 1"));

        List<PublicationDiagnostic> problems = gate.problems("c1", evidence(TESTS), List.of(
                new WorkspaceFile("src/Main.java", "class Main { int sum(int a, int b) { return a + b; } }"),
                new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER), new WorkspaceFile("tests/grading.yml", "a: 2")));

        assertThat(problems).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_HIDDEN_TESTS_UNCHANGED");
    }

    @Test
    void editingOnlyThePrivateReferenceSolutionKeepsThePlaceholderRefusal() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        String reference = "tests/reference/ar/edu/utn/Solution.java";
        starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile(reference, "// starter reference"));

        List<PublicationDiagnostic> problems = gate.problems("c1", evidence(TESTS), List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile(reference, "// the professor's real solution")));

        assertThat(problems).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_HIDDEN_TESTS_UNCHANGED");
    }

    @Test
    void editingOnlyTheTestsBuildFileKeepsThePlaceholderRefusal() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile("tests/pom.xml", "<project/>"));

        List<PublicationDiagnostic> problems = gate.problems("c1", evidence(TESTS), List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile("tests/pom.xml", "<project><!-- edited --></project>")));

        assertThat(problems).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_HIDDEN_TESTS_UNCHANGED");
    }

    /** Starter with the placeholder plus one non-test file under tests/; the professor edits only that file. */
    private List<PublicationDiagnostic> editingOnly(String path, String starterContent, String editedContent) {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile(path, starterContent));

        return gate.problems("c1", evidence(TESTS), List.of(
                new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile(path, editedContent)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"tests/hidden/HiddenTests.csproj", "tests/hidden/packages.lock.json",
            "tests/hidden/jest.config.js", "tests/hidden/pytest.ini", "tests/hidden/requirements.txt",
            "tests/hidden/tsconfig.json", "tests/hidden/package.json", "tests/pom.xml", "tests/build.gradle",
            "tests/README.md", "tests/hidden/.editorconfig"})
    void editingOnlyANonTestFileUnderTestsKeepsThePlaceholderRefusal(String path) {
        assertThat(editingOnly(path, "starter", "edited")).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_HIDDEN_TESTS_UNCHANGED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"tests/hidden/OrderServiceTests.cs", "tests/hidden/index.test.ts",
            "tests/hidden/index.test.js", "tests/hidden/test_orders.py", "tests/hidden/orders.sql"})
    void editingARealTestSourceOfAnotherStackLiftsThePlaceholderRefusal(String path) {
        assertThat(editingOnly(path, "starter", "edited")).isEmpty();
    }

    @Test
    void anEditedPlaceholderTestIsAcceptedEvenIfTheCodeIsTheStarter() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER));

        assertThat(gate.problems("c1", evidence(TESTS), List.of(new WorkspaceFile("src/Main.java", "class Main {}"),
                new WorkspaceFile(PLACEHOLDER_PATH, hiddenTest("assertEquals(3, Main.sum(1, 2));"))))).isEmpty();
    }

    @Test
    void anAddedHiddenTestFileMeansTheProfessorAuthoredTheSuite() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER));

        assertThat(gate.problems("c1", evidence(TESTS), List.of(new WorkspaceFile("src/Main.java", "class Main { }"),
                new WorkspaceFile(PLACEHOLDER_PATH, PLACEHOLDER),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/SumTest.java",
                        hiddenTest("assertEquals(3, Main.sum(1, 2));"))))).isEmpty();
    }

    @Test
    void aStarterWithoutHiddenTestsNeverTriggersThePlaceholderRefusal() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        starter(new WorkspaceFile("src/Main.java", "class Main {}"));

        assertThat(gate.problems("c1", evidence(TESTS), List.of(new WorkspaceFile("src/Main.java", "class Main { }"))))
                .isEmpty();
    }

    @Test
    void aStarterWithHiddenTestsUnderARemappedPathLogsAWarningInsteadOfSkippingSilently() {
        Logger gateLogger = (Logger) LoggerFactory.getLogger(ChallengeContentPublicationGate.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        gateLogger.addAppender(appender);
        try {
            typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
            String remapped = "components/api/tests/src/test/java/ar/edu/utn/hidden/MainTest.java";
            starter(new WorkspaceFile("src/Main.java", "class Main {}"), new WorkspaceFile(remapped, PLACEHOLDER));

            assertThat(gate.problems("c1", evidence(TESTS), List.of(
                    new WorkspaceFile("src/Main.java", "class Main { }"), new WorkspaceFile(remapped, PLACEHOLDER))))
                    .isEmpty();

            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .singleElement().asString().contains("Placeholder hidden-tests check skipped");
        } finally {
            gateLogger.detachAppender(appender);
        }
    }

    @Test
    void anUnreadableStarterIsReportedInsteadOfSkippingTheCheck() {
        typed("java-algorithms-auto-tests-v1", "Sum two numbers.");
        doThrow(new IllegalStateException()).when(snapshots).snapshotForChallengeType(any(), any(), any(), any());

        assertThat(gate.problems("c1", evidence(TESTS), List.of())).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_STARTER_UNVERIFIED");
    }

    @Test
    void anUncertifiedCurrentMainIsCertifiedOnTheSpotBeforeItIsFrozen() {
        when(challenge.getSanitizedTemplateCommitSha()).thenReturn("0".repeat(40));
        when(challenge.getVersionCommitSha()).thenReturn(MAIN);
        when(challenge.getId()).thenReturn("c1");
        when(workspace.certifyCurrentVersionOnDemand("c1")).thenReturn(true);
        when(workspace.missingContentAt(challenge, MAIN, TESTS)).thenReturn(List.of());

        assertThat(gate.problems("c1", evidence(TESTS), List.of()))
                .extracting(PublicationDiagnostic::code)
                .doesNotContain(ChallengeContentPublicationGate.TEMPLATE_NOT_CERTIFIED);
    }

    @Test
    void aMainThatCannotBeCertifiedIsNeverFrozen() {
        when(challenge.getSanitizedTemplateCommitSha()).thenReturn("0".repeat(40));
        when(challenge.getVersionCommitSha()).thenReturn(MAIN);
        when(challenge.getId()).thenReturn("c1");
        when(workspace.certifyCurrentVersionOnDemand("c1")).thenReturn(false);
        when(workspace.missingContentAt(challenge, MAIN, TESTS)).thenReturn(List.of());

        assertThat(gate.problems("c1", evidence(TESTS), List.of()))
                .extracting(PublicationDiagnostic::code)
                .contains(ChallengeContentPublicationGate.TEMPLATE_NOT_CERTIFIED);
    }
}

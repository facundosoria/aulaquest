package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The template save commits the professor's draft and nothing else: the starter hidden test of an added component,
 * its declaration and its suite of {@code tests/grading.yml} come from the add-component preview, so a save never
 * writes to the tests branch something the draft did not hold, and a selected component no suite scores keeps
 * warning that it does not score.
 */
class WorkspaceServiceStarterSuiteTest {

    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";

    /** The component the challenge was created with, graded by the suite of the professor. */
    private static final String BASE = "{\"id\":\"api\",\"technology_id\":\"java\",\"runtime_ref\":\"java\","
            + "\"function\":\"BACKEND\",\"mode\":\"CONSOLE\",\"root\":\".\","
            + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
            + "\"depends_on\":[],\"tests\":[]}";

    private static final WorkspaceFile BASE_TEST = new WorkspaceFile(
            "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
            "package ar.edu.utn.hidden;\n\nclass StudentQueryTest { }\n");

    private static final String HEAD = """
            # written by the professor
            schemaVersion: 1
            profile: java21-junit
            suites:
              - id: students
                points: 100   # the professor's weight
                select: { classes: [ar.edu.utn.hidden.StudentQueryTest] }
            """;

    private static final String MAP = "suite_to_component:\n  students: api\n";

    private static final String GRADING = HEAD + MAP;

    private GitProviderPort provider;
    private WorkspaceService service;

    @BeforeEach
    void setUp() {
        GitProviderFactory providerFactory = mock(GitProviderFactory.class);
        CourseGitConfigPort courseGitConfigPort = mock(CourseGitConfigPort.class);
        OrganizationGitRepositoryConfigPort organizationConfig = mock(OrganizationGitRepositoryConfigPort.class);
        PracticalChallengeJpaRepository challengeRepository = mock(PracticalChallengeJpaRepository.class);
        EventPublisher eventPublisher = mock(EventPublisher.class);
        provider = mock(GitProviderPort.class);
        TemplateWriteCoordinator writeCoordinator = mock(TemplateWriteCoordinator.class);
        TemplateRefReader refReader = mock(TemplateRefReader.class);
        when(refReader.readBranchRefs(any())).thenReturn(TemplateRefMap.empty());
        when(writeCoordinator.acquire(any(), any(), any())).thenAnswer(invocation -> new TemplateWriteLease(
                UUID.randomUUID(), invocation.getArgument(0), invocation.getArgument(1), "token",
                Instant.now().plusSeconds(300)));
        when(writeCoordinator.renew(any())).thenAnswer(invocation -> invocation.getArgument(0));
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");
        properties.setCommitAuthorEmailDomain("students.local");
        ProfessorIdentityProvider identities = mock(ProfessorIdentityProvider.class);
        when(identities.professorIdentityFor(any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(identities.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        service = new WorkspaceService(providerFactory, courseGitConfigPort, new WorkspaceAttemptGuard(properties),
                properties, new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L), mock(AttemptJpaRepository.class),
                challengeRepository, eventPublisher, new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(TeachingCourseAccessPolicy.class),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))),
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule(),
                        new JavaScriptToolchainModule())),
                writeCoordinator, refReader, mock(BugFixPreviewSaveGuard.class), identities);
        service.setOrganizationGitRepositoryConfigPort(organizationConfig);
        when(organizationConfig.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(
                GitProviderType.GITHUB, "org", URI.create("https://api.github.com"), 42L));
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .organizationId(UUID.fromString("33333333-3333-3333-3333-333333333333")).courseId("course-1")
                .userCreatorId("professor-1").statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template").build();
        challenge.recordRepositorySlug("add-two-numbers-teacher-login");
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(eventPublisher.practicalContentAnnounced(any())).thenReturn(true);
        when(courseGitConfigPort.findByCourseId("course-1")).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));
    }

    /**
     * A gradable component of each shape a starter exists for.
     * @param label what the case is
     * @param component the component JSON
     * @param starterPath where its starter lives on the tests branch
     * @param selector what the suite selects
     * @param support the project files the starter writes next to it
     * @param project the public files the component tree holds
     */
    record Case(String label, String component, String starterPath, String selector, List<String> support,
            List<WorkspaceFile> project) {

        Case(String label, String component, String starterPath, String selector) {
            this(label, component, starterPath, selector, List.of(), List.of());
        }

        String id() {
            return CompositionParser.parsePublic(composition(component).getBytes(StandardCharsets.UTF_8))
                    .document().components().get(0).id();
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static Stream<Arguments> cases() {
        return Stream.of(
                Arguments.of(new Case("java console", backend("java-backend", "java", "CONSOLE"),
                        "tests/components/java-backend/src/test/java/ar/edu/utn/hidden/JavaBackendStarterTest.java",
                        "ar.edu.utn.hidden.JavaBackendStarterTest")),
                Arguments.of(new Case("java spring-boot", backend("java-api", "java", "HTTP_SERVICE"),
                        "tests/components/java-api/src/test/java/ar/edu/utn/hidden/JavaApiStarterTest.java",
                        "ar.edu.utn.hidden.JavaApiStarterTest")),
                Arguments.of(new Case("javascript console", backend("js-console", "javascript", "CONSOLE"),
                        "tests/components/js-console/hidden/js-console-starter.test.js",
                        "hidden/js-console-starter.test.js")),
                Arguments.of(new Case("javascript frontend", frontend("web", "javascript"),
                        "tests/components/web/tests/hidden/web-starter.test.js",
                        "tests/hidden/web-starter.test.js")),
                Arguments.of(new Case("typescript frontend", frontend("web", "typescript"),
                        "tests/components/web/tests/hidden/web-starter.test.ts",
                        "tests/hidden/web-starter.test.ts")),
                Arguments.of(cSharpService()),
                Arguments.of(cSharpConsole()),
                Arguments.of(new Case("typescript console", backend("ts-console", "typescript", "CONSOLE"),
                        "tests/components/ts-console/hidden/ts-console-starter.test.ts",
                        "hidden/ts-console-starter.test.ts")));
    }

    private static Case cSharpService() {
        return new Case("csharp aspnet", backend("csharp-api", "csharp", "HTTP_SERVICE"),
                "tests/components/csharp-api/hidden/CsharpApiStarterTests.cs",
                "Exercise.Hidden.CsharpApiStarterTests", List.of(
                        "tests/components/csharp-api/hidden/HiddenTests.csproj",
                        "tests/components/csharp-api/hidden/packages.lock.json"), List.of());
    }

    private static Case cSharpConsole() {
        return new Case("csharp console", backend("csharp-backend", "csharp", "CONSOLE"),
                "tests/components/csharp-backend/hidden/CsharpBackendStarterTests.cs",
                "Exercise.Hidden.CsharpBackendStarterTests", List.of(
                        "tests/components/csharp-backend/hidden/HiddenTests.csproj",
                        "tests/components/csharp-backend/hidden/packages.lock.json"),
                List.of(new WorkspaceFile("components/csharp-backend/src/Exercise/Exercise.csproj",
                        "<Project Sdk=\"Microsoft.NET.Sdk\" />")));
    }

    /**
     * A save commits what the draft holds and adds nothing of its own: the starter, its declaration and its suite
     * reach the tests branch only when the add-component preview proposed them and the editor kept them.
     * @param added the component the draft adds without its starter
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void aSaveOfAnAddedComponentWithoutItsStarterAddsNothingOfItsOwn(Case added) {
        committed(composition(BASE), selection(), new WorkspaceFile("tests/grading.yml", GRADING));
        List<WorkspaceFile> hidden = new ArrayList<>(List.of(selection(added.id())));
        hidden.addAll(added.project());

        save(composition(BASE, added.component()), hidden.toArray(WorkspaceFile[]::new));

        CommitCommand command = testsCommit();
        assertThat(command.files()).extracting(WorkspaceFile::path)
                .noneMatch(path -> path.startsWith("tests/components/" + added.id() + "/"));
        assertThat(command.files()).filteredOn(file -> EvaluationDocument.PATH.equals(file.path()))
                .containsExactly(selection(added.id()));
        assertThat(command.files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .extracting(WorkspaceFile::content).allMatch(GRADING::equals);
    }

    /**
     * The proposal the editor applied reaches the tests branch byte for byte: the starter, its project files, the
     * evaluation that declares it and the grading file with its suite and map entry.
     * @param added the component the proposal adds
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void aSaveCommitsTheProposedStarterFilesUnchanged(Case added) {
        committed(composition(BASE), selection(), new WorkspaceFile("tests/grading.yml", GRADING));
        List<WorkspaceFile> proposal = new ArrayList<>(List.of(declared(added),
                new WorkspaceFile("tests/grading.yml", HEAD + suite(added) + MAP + "  " + added.id() + "-starter: "
                        + added.id() + "\n"),
                new WorkspaceFile(added.starterPath(), added.starterPath().endsWith(".cs")
                        ? "namespace Exercise.Hidden;\n\npublic class "
                                + added.selector().substring(added.selector().lastIndexOf('.') + 1) + " { }\n"
                        : "// the proposed starter of " + added.id() + "\n")));
        added.support().forEach(path -> proposal.add(new WorkspaceFile(path, "<!-- " + path + " -->\n")));
        List<WorkspaceFile> hidden = new ArrayList<>(proposal);
        hidden.addAll(added.project());

        save(composition(BASE, added.component()), hidden.toArray(WorkspaceFile[]::new));

        assertThat(testsCommit().files()).containsAll(proposal);
    }

    @Test
    void aPublicOnlySaveOfAChallengeWithAnUnscoredSelectedComponentWritesNothingToTheTestsBranch() {
        Case known = javaConsole();
        String composition = composition(BASE, known.component());
        WorkspaceFile selection = selection(known.id());
        committed(composition, selection, new WorkspaceFile("tests/grading.yml", GRADING));

        save(composition);

        verify(provider).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        assertNotScored(composition, selection, GRADING);
    }

    @Test
    void aSaveNoLongerGivesADeclaredStarterWithoutSuiteItsSuite() {
        Case known = javaConsole();
        String composition = composition(BASE, known.component());
        WorkspaceFile declared = declared(known);
        committed(composition, declared, new WorkspaceFile("tests/grading.yml", GRADING),
                new WorkspaceFile(known.starterPath(), "class JavaBackendStarterTest {}"));

        save(composition);

        verify(provider, never()).commitBranch(any(), any(), any());
        assertNotScored(composition, declared, GRADING);
    }

    @Test
    void aScoredChallengeIsNotTouchedAgain() {
        Case known = javaConsole();
        String composition = composition(BASE, known.component());
        committed(composition, declared(known), new WorkspaceFile(known.starterPath(), "class X {}"),
                new WorkspaceFile("tests/grading.yml", HEAD + suite(known)
                        + MAP + "  java-backend-starter: java-backend\n"));

        save(composition);

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aComponentAnotherSuiteAlreadyScoresKeepsItsWeights() {
        Case known = javaConsole();
        String composition = composition(BASE, known.component());
        WorkspaceFile own = new WorkspaceFile(
                "tests/components/java-backend/src/test/java/ar/edu/utn/hidden/OwnTest.java", "class OwnTest {}");
        committed(composition, declared(known), new WorkspaceFile(known.starterPath(), "class X {}"), own,
                new WorkspaceFile("tests/grading.yml", HEAD + "  - id: own\n    points: 40\n"
                        + "    select: { classes: [ar.edu.utn.hidden.OwnTest] }\n" + MAP + "  own: java-backend\n"));

        save(composition);

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    /**
     * A draft that carries one file of its own C# project for the added component commits it alone: the save never
     * completes the project with the bundled other half nor adds a starter next to it.
     * @param name the project file the save carries
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"HiddenTests.csproj", "packages.lock.json"})
    void aSaveCarryingOneFileOfItsOwnCSharpProjectCommitsItAlone(String name) {
        Case csharp = cSharpService();
        WorkspaceFile own = new WorkspaceFile("tests/components/csharp-api/hidden/" + name, "<!-- own -->");
        committed(composition(BASE), selection(csharp.id()));

        save(composition(BASE, csharp.component()), new WorkspaceFile("tests/grading.yml", GRADING), own);

        CommitCommand command = testsCommit();
        assertThat(command.files()).filteredOn(file -> file.path().startsWith("tests/components/csharp-api/"))
                .containsExactly(own);
        assertThat(command.files()).filteredOn(file -> EvaluationDocument.PATH.equals(file.path()))
                .extracting(WorkspaceFile::content).noneMatch(text -> text.contains("CsharpApiStarterTests"));
        assertThat(gradingOf(command)).isEqualTo(GRADING);
    }

    @Test
    void aGradingFileTheFoldersCannotMapIsLeftAsTheProfessorWroteIt() {
        Case known = javaConsole();
        String composition = composition(BASE, known.component());
        String legacy = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: old\n    points: 10\n"
                + "    select: { classes: [ar.edu.utn.hidden.OldTest] }\n";
        WorkspaceFile selection = selection(known.id());
        committed(composition, selection, new WorkspaceFile("tests/grading.yml", legacy),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/OldTest.java", "class OldTest {}"));

        save(composition);

        verify(provider).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        assertNotScored(composition, selection, legacy);
    }

    // A repair that is skipped stays visible: the component still warns that no suite scores it.
    private static void assertNotScored(String composition, WorkspaceFile selection, String grading) {
        CompositionDocument document = CompositionParser.parsePublic(composition.getBytes(StandardCharsets.UTF_8))
                .document();
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                selection.content().getBytes(StandardCharsets.UTF_8)).document();
        assertThat(CompositionValidator.publicationWarnings(document, evaluation,
                new GradingSuites().scoredBy(grading, evaluation))).extracting(CompositionWarning::code)
                .contains("COMPONENT_NOT_SCORED");
    }

    private static Case javaConsole() {
        return (Case) cases().findFirst().orElseThrow().get()[0];
    }

    private static String suite(Case added) {
        return "  - id: " + added.id() + "-starter\n"
                + "    name: \"" + added.id() + " starter\"\n"
                + "    points: 1\n"
                + "    visibility: score\n"
                + "    scoring: proportional\n"
                + "    select:\n"
                + "      classes: [\"" + added.selector() + "\"]\n";
    }

    private static String backend(String id, String technology, String mode) {
        return "{\"id\":\"" + id + "\",\"technology_id\":\"" + technology + "\",\"runtime_ref\":\"" + technology
                + "\",\"function\":\"BACKEND\",\"mode\":\"" + mode + "\",\"root\":\"components/" + id + "\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                + "\"depends_on\":[],\"tests\":[]}";
    }

    private static String frontend(String id, String technology) {
        return "{\"id\":\"" + id + "\",\"technology_id\":\"" + technology + "\",\"runtime_ref\":\"" + technology
                + "\",\"function\":\"FRONTEND\",\"mode\":\"BROWSER_DEV_SERVER\",\"root\":\"" + id + "\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                + "\"depends_on\":[],\"tests\":[],\"stack_id\":\"vite-react\"}";
    }

    private static String composition(String... components) {
        return "{\"composition_version\":2,\"catalog_version\":1,\"components\":["
                + String.join(",", components) + "]}";
    }

    private static WorkspaceFile selection(String... added) {
        List<String> ids = new ArrayList<>(List.of("api"));
        ids.addAll(List.of(added));
        return new WorkspaceFile("tests/composition-evaluation.json", "{\"composition_version\":2,"
                + "\"selected_components\":[\"" + String.join("\",\"", ids) + "\"],\"components\":[]}");
    }

    private static WorkspaceFile declared(Case known) {
        return new WorkspaceFile("tests/composition-evaluation.json", "{\"composition_version\":2,"
                + "\"selected_components\":[\"api\",\"" + known.id() + "\"],\"components\":[{\"component_id\":\""
                + known.id() + "\",\"source_root\":\"components/" + known.id() + "\",\"hidden_tests\":[{\"id\":"
                + "\"starter\",\"task\":\"test\",\"path\":\"" + known.starterPath() + "\"}]}]}");
    }

    private static List<WorkspaceFile> publicFiles(String composition) {
        return List.of(new WorkspaceFile("README.md", "# Add two numbers"), new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile(CompositionDocument.PATH, composition));
    }

    private void committed(String composition, WorkspaceFile... testsBranch) {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(publicFiles(composition));
        List<WorkspaceFile> files = new ArrayList<>(List.of(testsBranch));
        files.add(BASE_TEST);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(files);
    }

    private void save(String composition, WorkspaceFile... hidden) {
        List<WorkspaceFile> all = new ArrayList<>(publicFiles(composition));
        all.addAll(List.of(hidden));
        service.syncTemplate("challenge-1", "professor-1", all, List.of(), "Save content", null,
                Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));
    }

    private CommitCommand testsCommit() {
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), command.capture());
        return command.getValue();
    }

    private static String gradingOf(CommitCommand command) {
        return command.files().stream().filter(file -> "tests/grading.yml".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElseThrow();
    }

    private static EvaluationDocument evaluationOf(CommitCommand command) {
        return CompositionParser.parseEvaluation(command.files().stream()
                .filter(file -> "tests/composition-evaluation.json".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElseThrow().getBytes(StandardCharsets.UTF_8)).document();
    }
}

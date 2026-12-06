package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.ScaffoldPreviewHarness;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewRequest;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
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
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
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
 * Regression matrix of the starter suites, from the add-component preview to the save: for every starting challenge
 * (a Spring Boot api, an ASP.NET api, and a challenge with no stack whose project sits at the root) and every
 * component a professor can add, the preview proposes the starter of the added component, declares it in
 * {@code tests/composition-evaluation.json} and appends exactly one suite and one map entry to
 * {@code tests/grading.yml}, keeping every other byte of the professor's file; the editor applies the proposal to its
 * draft and the save stores exactly those bytes. The trees of the two stack challenges are the ones the Sandbox
 * contract tests read ({@code api/src/test/resources/practical-produced-trees/} there).
 */
class StarterMatrixRegressionTest {

    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String GRADING = "tests/grading.yml";
    private static final String MAP = "suite_to_component:";
    private static final String CONSOLE_PAIR = "/composition/starters/csharp/console/";
    private static final String WEB_PAIR = "/composition/starters/csharp/web/";
    private static final String STARTER_ONLY = "COMPONENT_STARTER_ONLY";

    private GitProviderPort provider;
    private WorkspaceService service;
    private PracticalChallengeJpaRepository challengeRepository;

    @BeforeEach
    void setUp() {
        GitProviderFactory providerFactory = mock(GitProviderFactory.class);
        CourseGitConfigPort courseGitConfigPort = mock(CourseGitConfigPort.class);
        OrganizationGitRepositoryConfigPort organizationConfig = mock(OrganizationGitRepositoryConfigPort.class);
        challengeRepository = mock(PracticalChallengeJpaRepository.class);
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
        when(eventPublisher.practicalContentAnnounced(any())).thenReturn(true);
        when(courseGitConfigPort.findByCourseId("course-1")).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));
    }

    /**
     * The challenge as it was created: its {@code api} component, its stack (null for a challenge with no stack, whose
     * project sits at the root), the public project files, the professor's hidden tests and grading file.
     * @param label what the challenge is
     * @param component the component JSON of {@code api}
     * @param stack the web stack the challenge was created with, or null
     * @param project the public project files
     * @param hidden the professor's files of the tests branch, besides the grading file and the evaluation
     * @param grading the professor's {@code tests/grading.yml}
     */
    record Start(String label, String component, String stack, List<WorkspaceFile> project,
            List<WorkspaceFile> hidden, String grading) {

        Start withGrading(String text) {
            return new Start(label, component, stack, project, hidden, text);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * A component the professor adds, with where its starter lands and what its suite selects.
     * @param label the stack the component is added with
     * @param id the component id
     * @param technology its catalog technology
     * @param function BACKEND or FRONTEND
     * @param stack the stack the add dialog picks, null when the preview chooses it
     * @param starterPath where its starter lives on the tests branch
     * @param selector what its starter suite selects
     */
    record Added(String label, String id, String technology, String function, String stack, String starterPath,
            String selector) {

        boolean csharp() {
            return starterPath.endsWith(".cs");
        }

        /** The C# hidden project written next to the starter: empty for any other language. */
        List<String> support() {
            return csharp() ? List.of(hiddenFolder() + "HiddenTests.csproj", hiddenFolder() + "packages.lock.json")
                    : List.of();
        }

        /** A console references the student project; a web service runs it as a host. */
        String bundledPair() {
            return "csharp-console".equals(label) ? CONSOLE_PAIR : WEB_PAIR;
        }

        ScaffoldPreviewRequest request() {
            return ScaffoldPreviewHarness.add(technology, function, id, "components/" + id, stack);
        }

        private String hiddenFolder() {
            return "tests/components/" + id + "/hidden/";
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static Stream<Arguments> matrix() {
        return Stream.of(springBootApi(), aspNetApi(), rootProject())
                .flatMap(start -> addable().stream().map(added -> Arguments.of(start, added)));
    }

    @ParameterizedTest(name = "{0} adds {1}")
    @MethodSource("matrix")
    void anAddedComponentGetsItsStarterAndOneSuiteKeepingTheProfessorBytes(Start start, Added added) {
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = preview(saved, added);
        save(ScaffoldPreviewHarness.applied(saved, response));

        assertThat(response.warnings()).filteredOn(warning -> STARTER_ONLY.equals(warning.code()))
                .extracting(ScaffoldPreviewResponse.DiagnosticView::componentId).containsExactly(added.id());
        CommitCommand command = testsCommit();
        assertThat(paths(command)).contains(added.starterPath()).containsAll(added.support());
        assertThat(contentOf(command, added.starterPath())).isEqualTo(proposed(response, added.starterPath()));
        EvaluationDocument evaluation = evaluationOf(command);
        assertThat(evaluation.components()).anySatisfy(entry -> {
            assertThat(entry.componentId()).isEqualTo(added.id());
            assertThat(entry.hiddenTests()).extracting(EvaluationDocument.HiddenTest::path)
                    .contains(added.starterPath());
        });
        String grading = gradingOf(command);
        assertThat(grading).isEqualTo(withStarterSuites(start.grading(), added))
                .isEqualTo(proposed(response, GRADING));
        assertThat(warnings(compositionOf(response), evaluation, grading)).doesNotContain("COMPONENT_NOT_SCORED");
        for (String support : added.support()) {
            String name = support.substring(support.lastIndexOf('/') + 1);
            assertThat(contentOf(command, support)).as(support).isEqualTo(resource(added.bundledPair() + name));
        }
    }

    static Stream<Arguments> goldens() {
        String junit = springBootApi().grading().replace("java21-spring", "java21-junit");
        return Stream.of(Arguments.of("csharp-aspnet-plus-java-spring-boot", aspNetApi(), added("java-console")),
                Arguments.of("csharp-aspnet-plus-javascript-frontend", aspNetApi(), added("javascript-frontend")),
                Arguments.of("java-spring-boot-plus-javascript-console", springBootApi().withGrading(junit),
                        added("javascript-console")),
                Arguments.of("java-spring-boot-plus-csharp-aspnet", springBootApi().withGrading(junit),
                        added("csharp-console")));
    }

    /** The goldens the Sandbox contract tests read are what a preview proposes and the save then stores. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("goldens")
    void theGoldenGradingFilesAreWhatAPreviewProposesAndTheSaveStores(String golden, Start start, Added added) {
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        save(ScaffoldPreviewHarness.applied(saved, preview(saved, added)));

        assertThat(gradingOf(testsCommit())).isEqualTo(resource("/golden/starter-suites/" + golden + ".yml"));
    }

    @Test
    void addingTwoComponentsInOneSaveAppendsBothSuitesInOrder() {
        Start start = aspNetApi();
        Added java = added("java-spring-boot");
        Added web = added("javascript-frontend");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);
        List<WorkspaceFile> draft = ScaffoldPreviewHarness.applied(saved, preview(saved, java));

        ScaffoldPreviewResponse second = ScaffoldPreviewHarness.preview(saved,
                ScaffoldPreviewHarness.addOnDraft(saved, draft, web.technology(), web.function(), web.id(),
                        "components/" + web.id(), web.stack()), service);
        save(ScaffoldPreviewHarness.applied(draft, second));

        assertThat(second.diagnostics()).isEmpty();
        assertThat(second.status()).isEqualTo("PROPOSED");
        assertThat(second.warnings()).filteredOn(warning -> STARTER_ONLY.equals(warning.code()))
                .extracting(ScaffoldPreviewResponse.DiagnosticView::componentId).containsExactly(web.id());
        assertThat(gradingOf(testsCommit())).isEqualTo(withStarterSuites(start.grading(), java, web));
    }

    @Test
    void aCrlfGradingFileKeepsItsLineEndingsAndComments() {
        Added added = added("javascript-console");
        Start start = springBootApi();
        Start crlf = start.withGrading(("# prof header\n" + start.grading() + "# trailing comment\n")
                .replace("\n", "\r\n"));
        List<WorkspaceFile> saved = saved(crlf);
        committed(crlf, saved);

        save(ScaffoldPreviewHarness.applied(saved, preview(saved, added)));

        assertThat(gradingOf(testsCommit())).isEqualTo(("# prof header\n" + withStarterSuites(start.grading(), added)
                + "# trailing comment\n").replace("\n", "\r\n"));
    }

    @Test
    void suitesWrittenAtColumnZeroGetAStarterSuiteAtColumnZero() {
        Added added = added("java-console");
        Start start = springBootApi().withGrading("schemaVersion: 1\nprofile: java21-spring\nsuite_to_component:\n"
                + "  students: api\nsuites:\n- id: students\n  points: 100\n  select:\n"
                + "    classes: [ar.edu.utn.hidden.StudentQueryTest]\n");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        save(ScaffoldPreviewHarness.applied(saved, preview(saved, added)));

        assertThat(gradingOf(testsCommit())).isEqualTo("schemaVersion: 1\nprofile: java21-spring\n"
                + "suite_to_component:\n  students: api\n  java-backend-starter: java-backend\n"
                + "suites:\n- id: students\n  points: 100\n  select:\n"
                + "    classes: [ar.edu.utn.hidden.StudentQueryTest]\n"
                + "- id: java-backend-starter\n  name: \"java-backend starter\"\n  points: 1\n"
                + "  visibility: score\n  scoring: proportional\n  select:\n"
                + "    classes: [\"ar.edu.utn.hidden.JavaBackendStarterTest\"]\n");
    }

    /** The professor's edits to the proposed starter reach the tests branch as they are. */
    @Test
    void anEditedStarterIsSavedAsTheProfessorLeftIt() {
        Start start = springBootApi();
        Added added = added("java-spring-boot");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);
        String edited = "package ar.edu.utn.hidden;\n\nclass JavaApiStarterTest { /* real checks */ }\n";
        List<WorkspaceFile> draft = new ArrayList<>(ScaffoldPreviewHarness.applied(saved, preview(saved, added)));
        draft.replaceAll(file -> added.starterPath().equals(file.path()) ? new WorkspaceFile(file.path(), edited)
                : file);

        save(draft);

        CommitCommand command = testsCommit();
        assertThat(contentOf(command, added.starterPath())).isEqualTo(edited);
        assertThat(gradingOf(command)).isEqualTo(withStarterSuites(start.grading(), added));
    }

    @Test
    void anAddedCSharpConsoleNextToTheProfessorsOwnDescriptorGetsNoStarter() {
        Start start = springBootApi();
        Added added = added("csharp-console");
        WorkspaceFile own = new WorkspaceFile("tests/components/csharp-backend/hidden/HiddenTests.csproj",
                "<Project/>");
        List<WorkspaceFile> saved = new ArrayList<>(saved(start));
        saved.add(own);
        committed(start, saved);

        ScaffoldPreviewResponse response = preview(saved, added);

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(ScaffoldPreviewResponse.ProposedFile::path)
                .noneMatch(path -> path.startsWith("tests/components/csharp-backend/"))
                .doesNotContain(GRADING);
        assertThat(response.warnings()).extracting(ScaffoldPreviewResponse.DiagnosticView::code)
                .doesNotContain(STARTER_ONLY);
    }

    @Test
    void addingSpringBootToAStacklessJavaChallengeProposesTheSpringProfile() {
        Start start = rootProject();
        Added added = added("java-spring-boot");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                ScaffoldPreviewHarness.gradingContract());

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(ScaffoldPreviewResponse.ProposedFile::path)
                .contains(GRADING);
        assertThat(proposed(response, GRADING)).contains("profile: java21-spring");
        assertThat(response.warnings()).anySatisfy(w -> {
            assertThat(w.code()).isEqualTo("GRADING_PROFILE_CHANGED");
            assertThat(w.componentId()).isEqualTo(added.id());
            assertThat(w.repairable()).isTrue();
            assertThat(w.message()).contains("java21-junit", "java21-spring");
        });

        service.setGradingContract(ScaffoldPreviewHarness.gradingContract());
        try {
            save(ScaffoldPreviewHarness.applied(saved, response));
            CommitCommand command = testsCommit();
            assertThat(gradingOf(command)).contains("profile: java21-spring");
        } finally {
            service.setGradingContract(null);
        }
    }

    @Test
    void addingSpringBootToAStacklessJavaJavaScriptChallengeProposesTheSpringProfile() {
        Start start = new Start("root project with web",
                component("api", "java", "BACKEND", "CONSOLE", ".", null) + ","
                        + component("web", "javascript", "FRONTEND", "BROWSER_DEV_SERVER", "frontend", null),
                null,
                List.of(new WorkspaceFile("pom.xml", "<project/>"),
                        new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                        new WorkspaceFile("frontend/package.json", "{}")),
                List.of(new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
                        "package ar.edu.utn.hidden;\n\nclass StudentQueryTest { }\n")),
                "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n    points: 100\n"
                        + "    select: { classes: [ar.edu.utn.hidden.StudentQueryTest] }\n" + MAP + "\n  students: api\n");
        Added added = added("java-spring-boot");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                FrontendKind.JAVASCRIPT, ScaffoldPreviewHarness.gradingContract());

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(proposed(response, GRADING)).contains("profile: java21-spring");
        assertThat(response.warnings()).anySatisfy(w -> {
            assertThat(w.code()).isEqualTo("GRADING_PROFILE_CHANGED");
            assertThat(w.componentId()).isEqualTo(added.id());
        });
    }

    @Test
    void addingSpringBootToACSharpChallengeKeepsTheProfile() {
        Start start = aspNetApi();
        Added added = added("java-spring-boot");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                ScaffoldPreviewHarness.gradingContract());

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(proposed(response, GRADING)).contains("profile: dotnet10-mstest");
        assertThat(response.warnings()).noneMatch(w -> "GRADING_PROFILE_CHANGED".equals(w.code()));
    }

    @Test
    void addingAConsoleToAJavaSpringChallengeKeepsTheProfile() {
        Start start = springBootApi();
        Added added = added("java-console");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                ScaffoldPreviewHarness.gradingContract());

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(proposed(response, GRADING)).contains("profile: java21-spring");
        assertThat(response.warnings()).noneMatch(w -> "GRADING_PROFILE_CHANGED".equals(w.code()));
    }

    @Test
    void addingAFrontendToAStacklessJavaChallengeKeepsTheProfile() {
        Start start = rootProject();
        Added added = added("javascript-frontend");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                ScaffoldPreviewHarness.gradingContract());

        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(proposed(response, GRADING)).contains("profile: java21-junit");
        assertThat(response.warnings()).noneMatch(w -> "GRADING_PROFILE_CHANGED".equals(w.code()));
    }

    @Test
    void addingSpringBootWhenComponentStacksDispatchIsDisabledIsRefusedWithoutRewritingTheProfile() {
        Start start = rootProject();
        Added added = added("java-spring-boot");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                ScaffoldPreviewHarness.gradingContract(false));

        assertThat(response.status()).isEqualTo("REJECTED");
        assertThat(response.proposedFiles()).isEmpty();
        assertThat(response.diagnostics()).extracting(ScaffoldPreviewResponse.DiagnosticView::code)
                .contains(GradingContractProblem.COMPONENT_STACKS_NOT_DISPATCHED);
        assertThat(response.warnings()).noneMatch(w -> "GRADING_PROFILE_CHANGED".equals(w.code()));
    }

    @Test
    void aDraftThatAlreadyDeclaredAnotherProfileIsNotRewritten() {
        Start start = rootProject().withGrading("schemaVersion: 1\nprofile: node22-vitest\nsuites:\n  - id: students\n    points: 100\n"
                + "    select: { classes: [ar.edu.utn.hidden.StudentQueryTest] }\n" + MAP + "\n  students: api\n");
        Added added = added("java-spring-boot");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service,
                ScaffoldPreviewHarness.gradingContract());

        assertThat(response.warnings()).noneMatch(w -> "GRADING_PROFILE_CHANGED".equals(w.code()));
    }

    /**
     * When the folders cannot map the professor's suites (the legacy layout), the preview still proposes the starter
     * and its declaration but no suite, the grading file stays as the professor wrote it and the component keeps
     * warning that it does not score.
     */
    @Test
    void anAddedComponentOfALegacyLayoutGetsItsStarterButNoSuite() {
        Added added = added("javascript-console");
        String legacy = "schemaVersion: 1\nprofile: java21-spring\nsuites:\n  - id: old\n    points: 10\n"
                + "    select: { classes: [ar.edu.utn.hidden.OldTest] }\n";
        Start start = new Start("legacy", springBootApi().component(), "spring-boot", springBootApi().project(),
                List.of(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/OldTest.java", "class OldTest {}")),
                legacy);
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = preview(saved, added);
        save(ScaffoldPreviewHarness.applied(saved, response));

        assertThat(response.proposedFiles()).extracting(ScaffoldPreviewResponse.ProposedFile::path)
                .contains(added.starterPath(), EvaluationDocument.PATH).doesNotContain(GRADING);
        assertThat(response.warnings()).extracting(ScaffoldPreviewResponse.DiagnosticView::code)
                .doesNotContain(STARTER_ONLY);
        CommitCommand command = testsCommit();
        assertThat(paths(command)).contains(added.starterPath());
        assertThat(warnings(compositionOf(response), evaluationOf(command), legacy)).contains("COMPONENT_NOT_SCORED");
    }

    @Test
    void aPublicOnlySaveOfAFullyScoredChallengeCommitsNoTests() {
        Start start = springBootApi();
        Added added = added("java-console");
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);
        List<WorkspaceFile> draft = ScaffoldPreviewHarness.applied(saved, preview(saved, added));
        committed(start, draft);

        List<WorkspaceFile> edited = new ArrayList<>(draft.stream().filter(file -> !file.path().startsWith("tests/"))
                .toList());
        edited.add(new WorkspaceFile("NOTES.md", "edited"));
        save(edited);

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void addingAnAngularSupportComponentProposesNoStarterNorSuite() {
        Start start = springBootApi();
        List<WorkspaceFile> saved = saved(start);
        committed(start, saved);

        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved,
                ScaffoldPreviewHarness.add("angular", "FRONTEND", "web-ng", "web-ng", null), service);

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(ScaffoldPreviewResponse.ProposedFile::path)
                .noneMatch(path -> path.startsWith("tests/components/web-ng/")).doesNotContain(GRADING);
        assertThat(response.warnings()).extracting(ScaffoldPreviewResponse.DiagnosticView::code)
                .doesNotContain(STARTER_ONLY);
    }

    private ScaffoldPreviewResponse preview(List<WorkspaceFile> saved, Added added) {
        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, added.request(), service);
        assertThat(response.diagnostics()).as(added.label()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        return response;
    }

    private static Start springBootApi() {
        String grading = "schemaVersion: 1\nprofile: java21-spring\nsuites:\n  - id: students\n    name: Students\n"
                + "    points: 100\n    visibility: score\n    scoring: proportional\n    select:\n"
                + "      classes: [ar.edu.utn.hidden.StudentQueryTest]\n" + MAP + "\n  students: api\n";
        return new Start("spring-boot api", component("api", "java", "BACKEND", "HTTP_SERVICE", "components/api",
                "spring-boot"), "spring-boot", apiProject(),
                List.of(new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
                        "package ar.edu.utn.hidden;\n\nclass StudentQueryTest { }\n")), grading);
    }

    /**
     * The public tree of a stack challenge under {@code components/api}. The template content check of a challenge
     * that records no language reads the Java slots, so every stack fixture carries them; {@code own} adds the
     * project files of the stack.
     */
    private static List<WorkspaceFile> apiProject(WorkspaceFile... own) {
        List<WorkspaceFile> files = new ArrayList<>(Arrays.asList(own));
        files.addAll(List.of(new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/consigna.md", "# c"),
                new WorkspaceFile("components/api/README.md", "# r"),
                new WorkspaceFile("components/api/starter/README.md", "s"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/api/src/test/java/ar/edu/utn/visible/VisibleTest.java",
                        "package ar.edu.utn.visible;\n\nclass VisibleTest { }\n")));
        return files;
    }

    private static Start aspNetApi() {
        String grading = "schemaVersion: 1\nprofile: dotnet10-mstest\nsuites:\n  - id: students\n    name: Students\n"
                + "    points: 100\n    visibility: score\n    scoring: proportional\n    select:\n"
                + "      classes: [Exercise.Hidden.StudentQueryTests]\n" + MAP + "\n  students: api\n";
        return new Start("aspnet api", component("api", "csharp", "BACKEND", "HTTP_SERVICE", "components/api",
                "aspnet-core"), "aspnet-core", apiProject(new WorkspaceFile(
                        "components/api/src/Exercise/Exercise.csproj", "<Project Sdk=\"Microsoft.NET.Sdk.Web\" />")),
                List.of(new WorkspaceFile("tests/components/api/hidden/StudentQueryTests.cs",
                                "namespace Exercise.Hidden;\n\npublic class StudentQueryTests { }\n"),
                        new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj",
                                resource(WEB_PAIR + "HiddenTests.csproj")),
                        new WorkspaceFile("tests/components/api/hidden/packages.lock.json",
                                resource(WEB_PAIR + "packages.lock.json"))), grading);
    }

    private static Start rootProject() {
        String grading = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n    points: 100\n"
                + "    select: { classes: [ar.edu.utn.hidden.StudentQueryTest] }\n" + MAP + "\n  students: api\n";
        return new Start("root project", component("api", "java", "BACKEND", "CONSOLE", ".", null), null,
                List.of(new WorkspaceFile("pom.xml", "<project/>"),
                        new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")),
                List.of(new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
                        "package ar.edu.utn.hidden;\n\nclass StudentQueryTest { }\n")), grading);
    }

    // The two legacy console stacks are never picked in the dialog: the preview gives one when the language needs it.
    private static List<Added> addable() {
        return List.of(
                java("java-console", "java-backend", null, "JavaBackend"),
                java("java-spring-boot", "java-api", "spring-boot", "JavaApi"),
                java("java-spring-boot-jpa-h2", "java-jpa", "spring-boot-jpa-h2", "JavaJpa"),
                csharp("csharp-console", "csharp-backend", null, "CsharpBackend"),
                csharp("csharp-aspnet-core", "csharp-api", "aspnet-core", "CsharpApi"),
                csharp("csharp-efcore", "csharp-ef", "aspnet-core-efcore-sqlite", "CsharpEf"),
                console("javascript-console", "js-console", "javascript", "js"),
                console("typescript-console", "ts-console", "typescript", "ts"),
                frontend("javascript-frontend", "web", "javascript", "js"),
                frontend("typescript-frontend", "webts", "typescript", "ts"));
    }

    private static Added added(String label) {
        return addable().stream().filter(added -> label.equals(added.label())).findFirst().orElseThrow();
    }

    private static Added java(String label, String id, String stack, String type) {
        return new Added(label, id, "java", "BACKEND", stack,
                "tests/components/" + id + "/src/test/java/ar/edu/utn/hidden/" + type + "StarterTest.java",
                "ar.edu.utn.hidden." + type + "StarterTest");
    }

    private static Added csharp(String label, String id, String stack, String type) {
        return new Added(label, id, "csharp", "BACKEND", stack,
                "tests/components/" + id + "/hidden/" + type + "StarterTests.cs",
                "Exercise.Hidden." + type + "StarterTests");
    }

    private static Added console(String label, String id, String technology, String extension) {
        String selector = "hidden/" + id + "-starter.test." + extension;
        return new Added(label, id, technology, "BACKEND", label, "tests/components/" + id + "/" + selector,
                selector);
    }

    private static Added frontend(String label, String id, String technology, String extension) {
        String selector = "tests/hidden/" + id + "-starter.test." + extension;
        return new Added(label, id, technology, "FRONTEND", label, "tests/components/" + id + "/" + selector,
                selector);
    }

    /** The professor's grading file with the starter suites appended to the suites and their entries to the map. */
    private static String withStarterSuites(String professor, Added... added) {
        int map = professor.indexOf(MAP);
        StringBuilder suites = new StringBuilder();
        StringBuilder entries = new StringBuilder();
        for (Added component : added) {
            suites.append("  - id: ").append(component.id()).append("-starter\n    name: \"").append(component.id())
                    .append(" starter\"\n    points: 1\n    visibility: score\n    scoring: proportional\n"
                            + "    select:\n      classes: [\"").append(component.selector()).append("\"]\n");
            entries.append("  ").append(component.id()).append("-starter: ").append(component.id()).append('\n');
        }
        return professor.substring(0, map) + suites + professor.substring(map) + entries;
    }

    private static String component(String id, String technology, String function, String mode, String root,
            String stack) {
        return "{\"id\":\"" + id + "\",\"technology_id\":\"" + technology + "\",\"runtime_ref\":\"" + technology
                + "\",\"function\":\"" + function + "\",\"mode\":\"" + mode + "\",\"root\":\"" + root + "\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                + "\"depends_on\":[],\"tests\":[]" + (stack == null ? "" : ",\"stack_id\":\"" + stack + "\"") + "}";
    }

    private static String composition(String... components) {
        return "{\"composition_version\":2,\"catalog_version\":1,\"components\":[" + String.join(",", components)
                + "]}";
    }

    // The evaluation of the tests branch: the professor's api with its hidden test.
    private static WorkspaceFile evaluation(Start start) {
        String sourceRoot = CompositionParser.parsePublic(composition(start.component())
                .getBytes(StandardCharsets.UTF_8)).document().components().get(0).root();
        return new WorkspaceFile(EvaluationDocument.PATH, "{\"composition_version\":2,\"selected_components\":"
                + "[\"api\"],\"components\":[{\"component_id\":\"api\",\"source_root\":\"" + sourceRoot
                + "\",\"hidden_tests\":[{\"id\":\"students\",\"task\":\"test\",\"path\":\""
                + start.hidden().get(0).path() + "\"}]}]}");
    }

    /** Both branches of the challenge as it was created, before any component is added. */
    private static List<WorkspaceFile> saved(Start start) {
        List<WorkspaceFile> files = new ArrayList<>(start.project());
        files.add(new WorkspaceFile("README.md", "# Add two numbers"));
        files.add(new WorkspaceFile(CompositionDocument.PATH, composition(start.component())));
        files.addAll(start.hidden());
        files.add(new WorkspaceFile(GRADING, start.grading()));
        files.add(evaluation(start));
        return files;
    }

    private void committed(Start start, List<WorkspaceFile> saved) {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .organizationId(UUID.fromString("33333333-3333-3333-3333-333333333333")).courseId("course-1")
                .userCreatorId("professor-1").statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .stackId(start.stack()).componentsLayout(start.stack() != null).build();
        challenge.recordRepositorySlug("add-two-numbers-teacher-login");
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(saved.stream()
                .filter(file -> !file.path().startsWith("tests/")).toList());
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(saved.stream()
                .filter(file -> file.path().startsWith("tests/")).toList());
    }

    private void save(List<WorkspaceFile> draft) {
        service.syncTemplate("challenge-1", "professor-1", draft, List.of(), "Save content", null,
                Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));
    }

    private CommitCommand testsCommit() {
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), command.capture());
        return command.getValue();
    }

    private static List<String> paths(CommitCommand command) {
        return command.files().stream().map(WorkspaceFile::path).toList();
    }

    private static String contentOf(CommitCommand command, String path) {
        return command.files().stream().filter(file -> path.equals(file.path())).map(WorkspaceFile::content)
                .findFirst().orElseThrow();
    }

    private static String proposed(ScaffoldPreviewResponse response, String path) {
        return response.proposedFiles().stream().filter(file -> path.equals(file.path()))
                .map(ScaffoldPreviewResponse.ProposedFile::content).findFirst().orElseThrow();
    }

    private static String compositionOf(ScaffoldPreviewResponse response) {
        return proposed(response, CompositionDocument.PATH);
    }

    private static String gradingOf(CommitCommand command) {
        return contentOf(command, GRADING);
    }

    private static EvaluationDocument evaluationOf(CommitCommand command) {
        return CompositionParser.parseEvaluation(contentOf(command, EvaluationDocument.PATH)
                .getBytes(StandardCharsets.UTF_8)).document();
    }

    private static List<String> warnings(String composition, EvaluationDocument evaluation, String grading) {
        CompositionDocument document = CompositionParser.parsePublic(composition.getBytes(StandardCharsets.UTF_8))
                .document();
        return CompositionValidator.publicationWarnings(document, evaluation,
                new GradingSuites().scoredBy(grading, evaluation)).stream().map(CompositionWarning::code).toList();
    }

    private static String resource(String path) {
        try (InputStream in = StarterMatrixRegressionTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.ScaffoldPreviewHarness;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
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
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Preview and save regressions for challenges with a legacy frontend kind (ANGULAR, JAVASCRIPT, etc.):
 * adding a component whose starter lives under {@code tests/components/<id>/} is proposed without misplaced-test
 * rejections and successfully saved.
 */
class ScaffoldPreviewFrontendKindRegressionTest {

    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String GRADING = "tests/grading.yml";
    private static final String MAP = "suite_to_component:";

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
     * Case A1: Java + Angular challenge with Spring Boot JPA stack.
     * Adding a TypeScript FRONTEND component proposes the starter and passes template sync.
     */
    @Test
    void addingATypeScriptFrontendToAJavaAngularSpringChallengeIsProposed() {
        String starterPath = "tests/components/typescript-frontend/tests/hidden/typescript-frontend-starter.test.ts";
        List<WorkspaceFile> saved = savedJavaAngularSpring();
        committed("spring-boot-jpa-h2", FrontendKind.ANGULAR, saved);

        ScaffoldPreviewRequest request = ScaffoldPreviewHarness.add("typescript", "FRONTEND", "typescript-frontend",
                "components/typescript-frontend", null);
        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, request, service,
                FrontendKind.ANGULAR);

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(ScaffoldPreviewResponse.ProposedFile::path)
                .contains(starterPath);

        save(ScaffoldPreviewHarness.applied(saved, response));
        CommitCommand command = testsCommit();
        assertThat(paths(command)).contains(starterPath);
    }

    /**
     * Case A2: Java + JavaScript challenge without a stack (adopted).
     * Adding a JavaScript BACKEND component proposes the starter and passes template sync.
     */
    @Test
    void addingAJavaScriptConsoleToAJavaJavaScriptChallengeIsProposed() {
        String starterPath = "tests/components/javascript-backend/hidden/javascript-backend-starter.test.js";
        List<WorkspaceFile> saved = savedJavaJavaScriptAdopted();
        committed(null, FrontendKind.JAVASCRIPT, saved);

        ScaffoldPreviewRequest request = ScaffoldPreviewHarness.add("javascript", "BACKEND", "javascript-backend",
                "components/javascript-backend", null);
        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, request, service,
                FrontendKind.JAVASCRIPT);

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
        assertThat(response.proposedFiles()).extracting(ScaffoldPreviewResponse.ProposedFile::path)
                .contains(starterPath);

        save(ScaffoldPreviewHarness.applied(saved, response));
        CommitCommand command = testsCommit();
        assertThat(paths(command)).contains(starterPath);
    }

    static Stream<Arguments> controls() {
        List<FrontendKind> kinds = List.of(FrontendKind.ANGULAR, FrontendKind.JAVASCRIPT);
        List<String[]> additions = List.of(
                new String[]{"java", "BACKEND", "java-backend", "components/java-backend", null},
                new String[]{"java", "BACKEND", "java-api", "components/java-api", "spring-boot"},
                new String[]{"java", "BACKEND", "java-jpa", "components/java-jpa", "spring-boot-jpa-h2"},
                new String[]{"csharp", "BACKEND", "csharp-backend", "components/csharp-backend", null},
                new String[]{"csharp", "BACKEND", "csharp-api", "components/csharp-api", "aspnet-core"},
                new String[]{"csharp", "BACKEND", "csharp-ef", "components/csharp-ef", "aspnet-core-efcore-sqlite"},
                new String[]{"javascript", "BACKEND", "js-console", "components/js-console", "javascript-console"},
                new String[]{"typescript", "BACKEND", "ts-console", "components/ts-console", "typescript-console"},
                new String[]{"javascript", "FRONTEND", "web-js", "components/web-js", "javascript-frontend"},
                new String[]{"typescript", "FRONTEND", "web-ts", "components/web-ts", "typescript-frontend"}
        );
        return kinds.stream().flatMap(kind -> additions.stream()
                .map(add -> Arguments.of(kind, add[0], add[1], add[2], add[3], add[4])));
    }

    /**
     * Controls: combinations with frontend kinds ANGULAR and JAVASCRIPT stay proposed.
     */
    @ParameterizedTest(name = "{0} adds {2}")
    @MethodSource("controls")
    void existingPassingCombinationsStayProposedUnderFrontendKind(FrontendKind kind, String tech, String function,
            String id, String root, String stack) {
        List<WorkspaceFile> saved = savedJavaAngularSpring();
        committed("spring-boot-jpa-h2", kind, saved);

        ScaffoldPreviewRequest request = ScaffoldPreviewHarness.add(tech, function, id, root, stack);
        ScaffoldPreviewResponse response = ScaffoldPreviewHarness.preview(saved, request, service, kind);

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("PROPOSED");
    }

    private static List<WorkspaceFile> savedJavaAngularSpring() {
        String composition = composition(
                component("api", "java", "BACKEND", "HTTP_SERVICE", "components/api", "spring-boot-jpa-h2"),
                component("web", "typescript", "FRONTEND", "BROWSER_DEV_SERVER", "frontend", "angular"));
        String grading = "schemaVersion: 1\nprofile: java21-spring\nsuites:\n  - id: students\n    points: 100\n"
                + "    select: { classes: [ar.edu.utn.hidden.StudentQueryTest] }\n" + MAP + "\n  students: api\n";
        List<WorkspaceFile> files = new ArrayList<>(List.of(
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/consigna.md", "# c"),
                new WorkspaceFile("components/api/README.md", "# r"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/api/src/test/java/ar/edu/utn/visible/VisibleTest.java",
                        "package ar.edu.utn.visible;\nclass VisibleTest {}\n"),
                new WorkspaceFile("frontend/package.json", "{}"),
                new WorkspaceFile("frontend/src/app.component.ts", "export class AppComponent {}"),
                new WorkspaceFile("frontend/README.md", "# Frontend"),
                new WorkspaceFile("frontend/package-lock.json", "{}"),
                new WorkspaceFile("frontend/angular.json", "{}"),
                new WorkspaceFile("frontend/tsconfig.json", "{}"),
                new WorkspaceFile("frontend/tsconfig.app.json", "{}"),
                new WorkspaceFile("frontend/proxy.conf.js", "module.exports = {};"),
                new WorkspaceFile("frontend/src/main.ts", "console.log();"),
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile(CompositionDocument.PATH, composition),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
                        "package ar.edu.utn.hidden;\nclass StudentQueryTest {}\n"),
                new WorkspaceFile(GRADING, grading),
                new WorkspaceFile(EvaluationDocument.PATH,
                        "{\"composition_version\":2,\"selected_components\":[\"api\"],\"components\":[{\"component_id\":\"api\",\"source_root\":\"components/api\",\"hidden_tests\":[{\"id\":\"students\",\"task\":\"test\",\"path\":\"tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java\"}]}]}")));
        return files;
    }

    private static List<WorkspaceFile> savedJavaJavaScriptAdopted() {
        String composition = composition(
                component("api", "java", "BACKEND", "CONSOLE", "components/api", null),
                component("web", "javascript", "FRONTEND", "BROWSER_DEV_SERVER", "frontend", null));
        String grading = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n  - id: students\n    points: 100\n"
                + "    select: { classes: [ar.edu.utn.hidden.StudentQueryTest] }\n" + MAP + "\n  students: api\n";
        List<WorkspaceFile> files = new ArrayList<>(List.of(
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/consigna.md", "# c"),
                new WorkspaceFile("components/api/README.md", "# r"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("frontend/package.json", "{}"),
                new WorkspaceFile("frontend/README.md", "# Frontend"),
                new WorkspaceFile("frontend/src/index.js", "console.log();"),
                new WorkspaceFile("frontend/package-lock.json", "{}"),
                new WorkspaceFile("frontend/index.html", "<html/>"),
                new WorkspaceFile("frontend/src/style.css", "body {}"),
                new WorkspaceFile("frontend/vitest.config.js", "export default {};"),
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile(CompositionDocument.PATH, composition),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java",
                        "package ar.edu.utn.hidden;\nclass StudentQueryTest {}\n"),
                new WorkspaceFile(GRADING, grading),
                new WorkspaceFile(EvaluationDocument.PATH,
                        "{\"composition_version\":2,\"selected_components\":[\"api\"],\"components\":[{\"component_id\":\"api\",\"source_root\":\"components/api\",\"hidden_tests\":[{\"id\":\"students\",\"task\":\"test\",\"path\":\"tests/components/api/src/test/java/ar/edu/utn/hidden/StudentQueryTest.java\"}]}]}")));
        return files;
    }

    private void committed(String stackId, FrontendKind frontendKind, List<WorkspaceFile> saved) {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .frontendKind(frontendKind)
                .profile(ProfileEntity.builder().language(LanguageEntity.builder().name("JAVA").build()).build())
                .build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .organizationId(UUID.fromString("33333333-3333-3333-3333-333333333333")).courseId("course-1")
                .userCreatorId("professor-1").statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .challengeType(type)
                .stackId(stackId).componentsLayout(stackId != null).build();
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

    private static String component(String id, String technology, String function, String mode, String root,
            String stack) {
        String tasks = "FRONTEND".equals(function)
                ? "{\"id\":\"run\",\"kind\":\"RUN\"}"
                : "{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}";
        return "{\"id\":\"" + id + "\",\"technology_id\":\"" + technology + "\",\"runtime_ref\":\"" + technology
                + "\",\"function\":\"" + function + "\",\"mode\":\"" + mode + "\",\"root\":\"" + root + "\","
                + "\"tasks\":[" + tasks + "],"
                + "\"depends_on\":[],\"tests\":[]" + (stack == null ? "" : ",\"stack_id\":\"" + stack + "\"") + "}";
    }

    private static String composition(String... components) {
        return "{\"composition_version\":2,\"catalog_version\":1,\"components\":[" + String.join(",", components)
                + "]}";
    }
}

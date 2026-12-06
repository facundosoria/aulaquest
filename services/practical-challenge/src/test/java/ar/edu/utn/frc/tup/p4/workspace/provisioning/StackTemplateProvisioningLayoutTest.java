package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.StackCompositionSeed;
import java.nio.charset.StandardCharsets;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentTemplateSources.TemplateSource;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.PinnedComponentTemplateSources;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.RepositoryNamingService;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The repository a challenge created with a web stack produces must be the repository its initial composition
 * describes: the whole stack template under {@code components/api} and, when a frontend was selected, the
 * {@code frontend/} subtree of the pinned frontend template next to it. The assertions read the tree the
 * provisioning job actually leaves in the provider, never an internal call.
 */
class StackTemplateProvisioningLayoutTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String STACK_ID = "spring-boot-jpa-h2";
    private static final String STACK_TEMPLATE = "https://git.test/org/base-template-java-springboot-h2";
    private static final String STACK_SHA = "7e94aac6cf3994e52d2aaf9e1d49ed0bda039b5f";
    private static final String FRONTEND_TEMPLATE = "https://git.test/org/base-template-java-angular";
    private static final String FRONTEND_SHA = "adf8a365d58dfd577eb287cebcd34d536cfd3e3f";
    private static final String FRONTEND_PIN = "app.toolchain.java.frontend.angular.base-template-repository";
    private static final String CSHARP_STACK_ID = "aspnet-core";
    private static final String CSHARP_STACK_TEMPLATE = "https://git.test/org/base-template-dotnet-webapi";
    private static final String CSHARP_STACK_SHA = "0b1c2d3e4f5a6b7c8d9e0f1a2b3c4d5e6f7a8b9c";
    private static final String CSHARP_FRONTEND_TEMPLATE = "https://git.test/org/base-template-csharp-angular";
    private static final String CSHARP_FRONTEND_SHA = "1c2d3e4f5a6b7c8d9e0f1a2b3c4d5e6f7a8b9c0d";
    private static final String CSHARP_FRONTEND_REPOSITORY_PIN =
            "app.toolchain.csharp.frontend.angular.base-template-repository";
    private static final String CSHARP_FRONTEND_COMMIT_PIN =
            "app.toolchain.csharp.frontend.angular.base-template-commit-sha";
    private static final String TYPESCRIPT_FRONTEND_TEMPLATE = "https://git.test/org/base-template-java-typescript";
    private static final String TYPESCRIPT_FRONTEND_SHA = "2d3e4f5a6b7c8d9e0f1a2b3c4d5e6f7a8b9c0d1e";
    private static final String TYPE_ID = "java-algorithms-auto-tests-v1";
    private static final String JAVA_CLASSIC_HIDDEN_TEST =
            "tests/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java";
    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final ChallengeProvisioningProperties properties = new ChallengeProvisioningProperties();
    private final OrganizationGitRepositoryConfigPort organizationConfigPort =
            mock(OrganizationGitRepositoryConfigPort.class);
    private final GitProviderFactory providerFactory = mock(GitProviderFactory.class);
    private final WorkspaceGitProperties gitProperties = new WorkspaceGitProperties();
    private final TemplateSnapshotService snapshots = mock(TemplateSnapshotService.class);
    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final RepositoryNamingService namingService = mock(RepositoryNamingService.class);
    private final PoolBaseContentCopier copier = mock(PoolBaseContentCopier.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final TemplateProvisioningSanitizer sanitizer = new TemplateProvisioningSanitizer(gitProperties);
    private final StackTemplateGitProvider provider = new StackTemplateGitProvider();

    private final OrganizationGitRepositoryConfig globalConfig = new OrganizationGitRepositoryConfig(
            GitProviderType.GITHUB, "org", java.net.URI.create("https://api.github.com"), 42L);

    private PracticalChallengeEntity challenge;

    @BeforeEach
    void setUp() {
        challenge = challengeOf(FrontendKind.NONE);

        when(repository.claimForProvisioning(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), eq(NOW),
                eq(NOW.plus(properties.getLease())), anyString(), anyInt())).thenReturn(1);
        when(repository.renewClaim(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING), anyString(), any()))
                .thenReturn(1);
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(repository.markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), anyString(), anyString(), any(), anyString(), anyString(), eq(NOW)))
                .thenReturn(1);
        when(organizationConfigPort.resolve(any())).thenReturn(globalConfig);
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(workspaceService.isProtectedTemplatePath(anyString()))
                .thenAnswer(call -> WorkspaceService.isPrivateTemplatePath(call.getArgument(0), ""));
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class))).thenReturn(new TemplateSnapshot(
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", STACK_TEMPLATE, "generated-tree",
                        List.of(new WorkspaceFile("README.md", "# Base"))));
    }

    @Test
    void aStackTemplateIsProvisionedUnderTheComponentRootOfItsComposition() {
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of(
                "pom.xml", "<project/>",
                "src/main/java/App.java", "class App {}",
                "README.md", "# Stack"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.mainPaths()).containsExactlyInAnyOrder(
                "components/api/pom.xml",
                "components/api/src/main/java/App.java",
                "components/api/README.md",
                ".gitignore");
        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(provider.lastRepositoryUrl()), eq(provider.mainSha()), any(),
                eq(provider.testsSha()), anyString(), eq(NOW));
    }

    @Test
    void aStackChallengeWithAnAngularFrontendAlsoGetsTheFrontendSubtreeOfItsPin() {
        useFrontend(FrontendKind.ANGULAR);
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of("pom.xml", "<project/>"));
        provider.seedTemplate(FRONTEND_TEMPLATE, FRONTEND_SHA, Map.of(
                "frontend/package.json", "{}",
                "frontend/src/main.ts", "console.log('hi');",
                "README.md", "# Composite template"));

        jobFor(angularEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.mainPaths()).containsExactlyInAnyOrder(
                "components/api/pom.xml",
                "frontend/package.json",
                "frontend/src/main.ts",
                ".gitignore");
    }

    @Test
    void aStackChallengeWithAFrontendAndNoFrontendPinIsRefusedNamingThePin() {
        useFrontend(FrontendKind.ANGULAR);
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of("pom.xml", "<project/>"));
        when(repository.markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), anyString(), eq(NOW))).thenReturn(1);
        ListAppender<ILoggingEvent> logged = captureLogs();

        try {
            jobFor(new MockEnvironment()).run(CHALLENGE_ID);
        } finally {
            releaseLogs(logged);
        }

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(),
                eq(PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED.code()), eq(NOW));
        assertThat(provider.createdRepositoryCount()).isZero();
        assertThat(messages(logged)).anySatisfy(message -> assertThat(message).contains(FRONTEND_PIN));
    }

    @Test
    void aCSharpStackChallengeWithAnAngularFrontendGetsTheStackAndTheFrontendTrees() {
        useCSharpChallenge(FrontendKind.ANGULAR);
        provider.seedTemplate(CSHARP_STACK_TEMPLATE, CSHARP_STACK_SHA, Map.of("app.csproj", "<Project/>"));
        provider.seedTemplate(CSHARP_FRONTEND_TEMPLATE, CSHARP_FRONTEND_SHA, Map.of(
                "frontend/package.json", "{}",
                "frontend/src/main.ts", "console.log('hi');",
                "README.md", "# C# composite template"));

        jobFor(csharpAngularEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.mainPaths()).containsExactlyInAnyOrder(
                "components/api/app.csproj",
                "frontend/package.json",
                "frontend/src/main.ts",
                ".gitignore");
    }

    @Test
    void aMissingCSharpFrontendPinIsRefusedNamingTheCSharpKey() {
        useCSharpChallenge(FrontendKind.ANGULAR);
        provider.seedTemplate(CSHARP_STACK_TEMPLATE, CSHARP_STACK_SHA, Map.of("app.csproj", "<Project/>"));
        when(repository.markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(), anyString(), eq(NOW))).thenReturn(1);
        ListAppender<ILoggingEvent> logged = captureLogs();

        try {
            jobFor(new MockEnvironment()).run(CHALLENGE_ID);
        } finally {
            releaseLogs(logged);
        }

        verify(repository).markFailed(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.FAILED), anyString(),
                eq(PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED.code()), eq(NOW));
        assertThat(provider.createdRepositoryCount()).isZero();
        assertThat(messages(logged)).anySatisfy(message -> assertThat(message)
                .contains(CSHARP_FRONTEND_REPOSITORY_PIN));
    }

    @Test
    void aCSharpFrontendComponentReadsTheCSharpFrontendSectionNotTheJavaOne() {
        PinnedComponentTemplateSources sources = new PinnedComponentTemplateSources(
                new BaseTemplateResolver(ToolchainProperties.from(csharpAngularEnvironment())), null, null,
                (repository, commit, organization) -> List.of());

        TemplateSource csharp = sources.resolve("angular", ExecutionFunction.FRONTEND, ProgrammingLanguage.CSHARP);
        TemplateSource java = sources.resolve("angular", ExecutionFunction.FRONTEND);

        assertThat(csharp.verified()).isTrue();
        assertThat(csharp.repository()).isEqualTo(CSHARP_FRONTEND_TEMPLATE);
        assertThat(csharp.commitSha()).isEqualTo(CSHARP_FRONTEND_SHA);
        assertThat(csharp.subtree()).isEqualTo("frontend/");
        assertThat(java.verified()).isFalse();
    }

    @Test
    void privateTemplateContentNeverReachesTheComponentRootOfTheStudentTree() {
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of(
                "pom.xml", "<project/>",
                "tests/hidden/VisibleTest.java", "class VisibleTest {}",
                "grading.yml", "profile: java21-spring"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.mainPaths()).containsExactlyInAnyOrder("components/api/pom.xml", ".gitignore");
        assertThat(provider.testsPaths()).contains("tests/hidden/VisibleTest.java", "tests/grading.yml");
    }

    @Test
    void theHiddenTestsTheStackTemplateShipsOnItsTestsBranchMoveUnderTheBackendComponent() {
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of("pom.xml", "<project/>"));
        provider.seedTemplateTests(STACK_TEMPLATE, Map.of(
                "tests/grading.yml", "profile: java21-spring",
                "tests/reference/ar/edu/utn/student/StudentService.java", "// reference",
                JAVA_CLASSIC_HIDDEN_TEST, "// hidden"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.testsPaths()).contains(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java",
                "tests/grading.yml",
                "tests/reference/ar/edu/utn/student/StudentService.java")
                .noneMatch(path -> path.startsWith("tests/src/"));
        assertThat(provider.testsContent(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java"))
                .isEqualTo("// hidden");
        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(provider.lastRepositoryUrl()), eq(provider.mainSha()), any(),
                eq(provider.testsSha()), anyString(), eq(NOW));
    }

    @Test
    void theHiddenMsTestProjectACSharpStackShipsOnItsTestsBranchMovesUnderTheBackendComponent() {
        useCSharpChallenge(FrontendKind.NONE);
        provider.seedTemplate(CSHARP_STACK_TEMPLATE, CSHARP_STACK_SHA, Map.of("app.csproj", "<Project/>"));
        provider.seedTemplateTests(CSHARP_STACK_TEMPLATE, Map.of(
                "tests/grading.yml", "profile: dotnet10-mstest",
                "tests/reference/src/Exercise/Students/StudentService.cs", "// reference",
                "tests/hidden/HiddenTests.csproj", "<Project/>",
                "tests/hidden/packages.lock.json", "{}",
                "tests/hidden/StudentQueryTests.cs", "// hidden"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.testsPaths()).contains(
                "tests/components/api/hidden/HiddenTests.csproj",
                "tests/components/api/hidden/packages.lock.json",
                "tests/components/api/hidden/StudentQueryTests.cs",
                "tests/grading.yml",
                "tests/reference/src/Exercise/Students/StudentService.cs")
                .noneMatch(path -> path.startsWith("tests/hidden/"));
    }

    @Test
    void aHiddenTestOfTheTestsBranchThatDiffersFromTheComponentCopyKeepsTheComponentCopy() {
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of(
                "pom.xml", "<project/>",
                JAVA_CLASSIC_HIDDEN_TEST, "// hidden from main"));
        provider.seedTemplateTests(STACK_TEMPLATE, Map.of(
                "tests/grading.yml", "profile: java21-spring",
                JAVA_CLASSIC_HIDDEN_TEST, "// hidden from the tests branch"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.testsContent(
                "tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java"))
                .isEqualTo("// hidden from main");
        assertThat(provider.testsPaths()).noneMatch(path -> path.startsWith("tests/src/"));
        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(provider.lastRepositoryUrl()), eq(provider.mainSha()), any(),
                eq(provider.testsSha()), anyString(), eq(NOW));
        verify(repository, never()).markFailed(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aHiddenTestTheTestsBranchAlreadyHoldsUnderTheComponentWithTheSameBytesIsOnlyRemovedFromTheClassicPath() {
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of(
                "pom.xml", "<project/>",
                JAVA_CLASSIC_HIDDEN_TEST, "// hidden"));
        provider.seedTemplateTests(STACK_TEMPLATE, Map.of(
                "tests/grading.yml", "profile: java21-spring",
                JAVA_CLASSIC_HIDDEN_TEST, "// hidden"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.testsPaths())
                .contains("tests/components/api/src/test/java/ar/edu/utn/hidden/StudentPrefixHiddenTest.java")
                .noneMatch(path -> path.startsWith("tests/src/"));
    }

    @Test
    void aComposedAngularStackWritesAMergedRootGitignore() {
        useFrontend(FrontendKind.ANGULAR);
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of(
                "pom.xml", "<project/>",
                ".gitignore", "target/\n*.class\n"));
        provider.seedTemplate(FRONTEND_TEMPLATE, FRONTEND_SHA, Map.of(
                "frontend/package.json", "{}",
                ".gitignore", "# Frontend\nnode_modules/\ndist/\ncoverage/\n"));

        jobFor(angularEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.mainPaths()).contains(".gitignore", "components/api/.gitignore");
        String root = provider.mainContent(".gitignore");
        assertThat(root.lines().map(String::trim).filter(line -> !line.isEmpty()).toList())
                .contains("target/", "*.class", "# Frontend", "node_modules/", "dist/", "coverage/", ".angular/")
                .doesNotHaveDuplicates();
        assertThat(provider.mainContent("components/api/.gitignore")).isEqualTo("target/\n*.class\n");
    }

    @Test
    void aStackWithoutAFrontendStillIgnoresItsBackendBuildOutput() {
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of("pom.xml", "<project/>"));

        jobFor(new MockEnvironment()).run(CHALLENGE_ID);

        assertThat(provider.mainContent(".gitignore")).contains("target/").doesNotContain("node_modules/");
    }

    /**
     * Issue #657, review of PR #659: a Spring Boot bug-fixing challenge with a TypeScript frontend, provisioned end to
     * end. The stack layout writes the evaluation on main, the bug-fixing seed runs next, and only then the real
     * sanitizer moves the evaluation to the tests branch, copying a file that branch lacks and refusing one it holds
     * with other content. The seed must update the evaluation where it is, or the frontend is never graded.
     */
    @Test
    void aSpringBootBugFixingChallengeWithATypeScriptFrontendIsProvisionedWithTheFrontendGraded() {
        useBugFixingChallenge(FrontendKind.TYPESCRIPT);
        provider.seedTemplate(STACK_TEMPLATE, STACK_SHA, Map.of(
                "pom.xml", "<project/>",
                "src/main/java/ar/edu/utn/student/StudentService.java", "class StudentService {}",
                "src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java", "class StudentServiceVisibleTest {}"));
        provider.seedTemplateTests(STACK_TEMPLATE, Map.of(
                "tests/grading.yml", "schemaVersion: 1\nprofile: java21-spring\nsuites:\n  - id: students\n"
                        + "    points: 100\n    scoring: proportional\n    select:\n"
                        + "      classes: [ar.edu.utn.hidden.StudentPrefixHiddenTest]\n",
                JAVA_CLASSIC_HIDDEN_TEST, "// hidden"));
        provider.seedTemplate(TYPESCRIPT_FRONTEND_TEMPLATE, TYPESCRIPT_FRONTEND_SHA, Map.of(
                "frontend/package.json", "{}",
                "frontend/src/main.ts", "export const total = 1;"));
        ChallengeProvisioningJob job = jobFor(typescriptEnvironment());
        job.setCompositionSeed(stackCompositionSeed());
        job.setLanguagePolicy(gradingTypeScriptFrontend());

        job.run(CHALLENGE_ID);

        verify(repository).markProvisioned(eq(CHALLENGE_ID), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(provider.lastRepositoryUrl()), eq(provider.mainSha()), any(),
                eq(provider.testsSha()), anyString(), eq(NOW));
        assertThat(provider.mainPaths()).doesNotContain(EvaluationDocument.PATH);
        EvaluationDocument evaluation = CompositionParser.parseEvaluation(
                provider.testsContent(EvaluationDocument.PATH).getBytes(StandardCharsets.UTF_8)).document();
        assertThat(evaluation.selectedComponents()).containsExactly("api", "web");
        assertThat(evaluation.components()).anySatisfy(component -> {
            assertThat(component.componentId()).isEqualTo("web");
            assertThat(component.sourceRoot()).isEqualTo("frontend");
        });
        assertThat(provider.testsPaths()).contains("tests/components/web/tests/hidden/bug-fix.test.ts",
                "tests/components/api/src/test/java/ar/edu/utn/hidden/ShippingBoundaryTest.java");
        String grading = provider.testsContent("tests/grading.yml");
        assertThat(grading).contains("profile: java21-spring", "- id: frontend",
                "classes: [\"tests/hidden/bug-fix.test.ts\"]");
        assertThat(SuiteToComponentDerivation.mapping(testsBranchFiles())).contains(
                Map.of("boundary", "api", "rules", "api", "frontend", "web"));
        assertThat(grading).endsWith("suite_to_component:\n  boundary: api\n  rules: api\n  frontend: web\n");

        // A retry after the sanitizer finds both branches seeded and writes nothing.
        assertThat(SpringBootBugFixSeed.commands(mainBranchFiles(), testsBranchFiles(), FrontendKind.TYPESCRIPT))
                .isEmpty();
    }

    private void useBugFixingChallenge(FrontendKind frontendKind) {
        LanguageEntity language = LanguageEntity.builder().id("java").name(ProgrammingLanguage.JAVA.name()).build();
        ProfileEntity profile = ProfileEntity.builder().id("java-bug-fixing").language(language).build();
        challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-fixing-typescript-v1")
                        .frontendKind(frontendKind).profile(profile).build())
                .stackId(STACK_ID)
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .creationDatetime(NOW)
                .build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }

    /** The composition the stack seed derives for Spring Boot + TypeScript, as a provisioned repository holds it. */
    private static StackCompositionSeed stackCompositionSeed() {
        StackCompositionSeed seed = mock(StackCompositionSeed.class);
        when(seed.files(anyString(), any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile(CompositionDocument.PATH, """
                        {"composition_version": 2, "catalog_version": 1, "components": [
                          {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
                           "mode": "HTTP_SERVICE", "root": "components/api",
                           "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
                           "depends_on": [], "tests": [], "stack_id": "spring-boot-jpa-h2"},
                          {"id": "web", "technology_id": "typescript", "runtime_ref": "node", "function": "FRONTEND",
                           "mode": "BROWSER_DEV_SERVER", "root": "frontend",
                           "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
                           "depends_on": [], "tests": [], "stack_id": "typescript-frontend"}]}
                        """),
                new WorkspaceFile(EvaluationDocument.PATH, """
                        {"composition_version": 2, "selected_components": ["api"], "components": [
                          {"component_id": "api", "source_root": "components/api", "hidden_tests": [
                            {"id": "starter", "task": "test",
                             "path": "tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java"}]}]}
                        """),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java",
                        "class ApiStarterTest {}")));
        return seed;
    }

    private static ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy gradingTypeScriptFrontend() {
        var policy = mock(ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class);
        when(policy.isGradedFrontendBugFixing(ChallengeType.BUG_FIXING, ProgrammingLanguage.JAVA,
                FrontendKind.TYPESCRIPT, STACK_ID)).thenReturn(true);
        return policy;
    }

    private static MockEnvironment typescriptEnvironment() {
        return new MockEnvironment()
                .withProperty("app.toolchain.java.frontend.typescript.base-template-repository",
                        TYPESCRIPT_FRONTEND_TEMPLATE)
                .withProperty("app.toolchain.java.frontend.typescript.base-template-commit-sha",
                        TYPESCRIPT_FRONTEND_SHA);
    }

    private List<WorkspaceFile> mainBranchFiles() {
        return provider.mainPaths().stream().map(path -> new WorkspaceFile(path, provider.mainContent(path)))
                .toList();
    }

    private List<WorkspaceFile> testsBranchFiles() {
        return provider.testsPaths().stream().map(path -> new WorkspaceFile(path, provider.testsContent(path)))
                .toList();
    }

    private void useFrontend(FrontendKind frontendKind) {
        challenge = challengeOf(frontendKind);
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }

    private void useCSharpChallenge(FrontendKind frontendKind) {
        LanguageEntity language = LanguageEntity.builder().id("csharp").name(ProgrammingLanguage.CSHARP.name())
                .build();
        ProfileEntity profile = ProfileEntity.builder().id("csharp-web-v1").language(language).build();
        challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id("csharp-web-angular-v1")
                        .frontendKind(frontendKind).profile(profile).build())
                .stackId(CSHARP_STACK_ID)
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .creationDatetime(NOW)
                .build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
    }

    private static PracticalChallengeEntity challengeOf(FrontendKind frontendKind) {
        return PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .challengeType(ChallengeTypeEntity.builder().id(TYPE_ID).frontendKind(frontendKind).build())
                .stackId(STACK_ID)
                .repositoryUrl("org/challenge-1-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .creationDatetime(NOW)
                .build();
    }

    private ChallengeProvisioningJob jobFor(MockEnvironment environment) {
        ChallengeProvisioningJob job = new ChallengeProvisioningJob(repository, properties, organizationConfigPort,
                providerFactory, new BaseTemplateResolver(ToolchainProperties.from(environment)), gitProperties,
                snapshots, workspaceService, sanitizer, copier, ProvisioningTimings.logOnly(), namingService, clock,
                events, mock(TemplateWriteCoordinator.class));
        job.setStackBaseTemplates(springStacks());
        return job;
    }

    private static MockEnvironment angularEnvironment() {
        return new MockEnvironment()
                .withProperty(FRONTEND_PIN, FRONTEND_TEMPLATE)
                .withProperty("app.toolchain.java.frontend.angular.base-template-commit-sha", FRONTEND_SHA);
    }

    private static MockEnvironment csharpAngularEnvironment() {
        return new MockEnvironment()
                .withProperty(CSHARP_FRONTEND_REPOSITORY_PIN, CSHARP_FRONTEND_TEMPLATE)
                .withProperty(CSHARP_FRONTEND_COMMIT_PIN, CSHARP_FRONTEND_SHA);
    }

    private static StackBaseTemplates springStacks() {
        Map<String, WebStackSettings> settings = Map.of(
                STACK_ID, new WebStackSettings(true, "java21-spring", STACK_TEMPLATE, STACK_SHA),
                CSHARP_STACK_ID, new WebStackSettings(true, "dotnet10-mstest", CSHARP_STACK_TEMPLATE,
                        CSHARP_STACK_SHA));
        WebStackTemplateSources templates = new WebStackTemplateSources(settings::get,
                (repositoryUrl, commitSha, organizationId) -> List.of());
        WebStackAvailabilityService availability = new WebStackAvailabilityService(() -> contract(),
                definition -> Optional.empty(), templates, settings::get);
        return new StackBaseTemplates(availability, templates, settings::get);
    }

    private static WebStackContract contract() {
        try (InputStream in = StackTemplateProvisioningLayoutTest.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            if (in == null) {
                throw new IllegalStateException("The bundled stack contract is missing");
            }
            return WebStackContractReader.parse(in.readAllBytes());
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static ListAppender<ILoggingEvent> captureLogs() {
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        ((Logger) LoggerFactory.getLogger(ChallengeProvisioningJob.class)).addAppender(appender);
        return appender;
    }

    private static void releaseLogs(ListAppender<ILoggingEvent> appender) {
        ((Logger) LoggerFactory.getLogger(ChallengeProvisioningJob.class)).detachAppender(appender);
    }

    private static List<String> messages(ListAppender<ILoggingEvent> appender) {
        List<String> messages = new ArrayList<>();
        for (ILoggingEvent event : appender.list) {
            IThrowableProxy thrown = event.getThrowableProxy();
            messages.add(event.getFormattedMessage() + " " + (thrown == null ? "" : thrown.getMessage()));
        }
        return messages;
    }

    /**
     * Provider that generates a repository from a seeded template tree and keeps the files of each branch in
     * memory, so the test can read the tree the job produced.
     */
    private static final class StackTemplateGitProvider implements GitProviderPort {

        private static final String MAIN = "main";
        private static final String TESTS = "tests";

        private final Map<String, Map<String, Map<String, String>>> templates = new LinkedHashMap<>();
        private final Map<String, Map<String, String>> templateTests = new LinkedHashMap<>();
        private final Map<String, Repository> repositories = new LinkedHashMap<>();
        private final Map<String, PreparedTree> prepared = new LinkedHashMap<>();
        private int sequence;

        void seedTemplate(String repositoryUrl, String commitSha, Map<String, String> files) {
            templates.computeIfAbsent(repositoryUrl, key -> new LinkedHashMap<>()).put(commitSha, files);
        }

        void seedTemplateTests(String repositoryUrl, Map<String, String> files) {
            templateTests.put(repositoryUrl, files);
        }

        int createdRepositoryCount() {
            return repositories.size();
        }

        String lastRepositoryUrl() {
            return repositories.isEmpty() ? null : repositories.keySet().iterator().next();
        }

        String mainSha() {
            return repositories.get(lastRepositoryUrl()).mainSha;
        }

        String testsSha() {
            return repositories.get(lastRepositoryUrl()).testsSha;
        }

        Set<String> mainPaths() {
            return Set.copyOf(repositories.get(lastRepositoryUrl()).main.keySet());
        }

        String mainContent(String path) {
            return repositories.get(lastRepositoryUrl()).main.get(path);
        }

        Set<String> testsPaths() {
            return Set.copyOf(repositories.get(lastRepositoryUrl()).tests.keySet());
        }

        String testsContent(String path) {
            return repositories.get(lastRepositoryUrl()).tests.get(path);
        }

        @Override
        public GitProviderType getProviderType() {
            return GitProviderType.GITHUB;
        }

        @Override
        public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig config,
                CreateTemplateCommand command) {
            Map<String, Map<String, String>> commits = templates.get(command.baseTemplateRepository());
            Map<String, String> source = commits == null ? null : commits.values().stream().findFirst().orElse(null);
            if (source == null) {
                throw new ProviderNotFoundException("No seeded template for " + command.baseTemplateRepository());
            }
            Repository created = new Repository();
            created.main.putAll(source);
            created.mainSha = nextSha("main");
            // Like GitHub, a generated repository also gets the tests branch of its template, when it has one.
            Map<String, String> tests = templateTests.get(command.baseTemplateRepository());
            if (tests != null) {
                created.tests.putAll(tests);
                created.testsSha = nextSha(TESTS);
                created.trees.put(created.testsSha, Map.copyOf(created.tests));
            }
            String url = "local://" + command.repositoryName();
            repositories.put(url, created);
            return new WorkspaceRepository("repo-" + sequence, url, MAIN, created.mainSha);
        }

        @Override
        public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig config, String repositoryId, String ref) {
            Map<String, String> files = filesOf(repositoryId, ref);
            return files.entrySet().stream().map(entry -> new WorkspaceFile(entry.getKey(), entry.getValue()))
                    .toList();
        }

        private Map<String, String> filesOf(String repositoryId, String ref) {
            Repository repository = repositories.get(repositoryId);
            if (repository != null) {
                return TESTS.equals(ref) ? repository.tests
                        : repository.trees.getOrDefault(ref, repository.main);
            }
            Map<String, Map<String, String>> commits = templates.get(repositoryId);
            if (commits != null && commits.containsKey(ref)) {
                return commits.get(ref);
            }
            throw new ProviderNotFoundException("No files for " + repositoryId + " at " + ref);
        }

        @Override
        public ResolvedGitRef resolveRef(GitCourseConfig config, String repositoryId, String ref) {
            Repository repository = require(repositoryId);
            if (MAIN.equals(ref)) {
                return new ResolvedGitRef(repository.mainSha, repository.mainSha);
            }
            if (TESTS.equals(ref)) {
                return new ResolvedGitRef(repository.testsSha, repository.testsSha);
            }
            return new ResolvedGitRef(ref, ref);
        }

        @Override
        public CommitResult commitCode(GitCourseConfig config, String repositoryId, CommitCommand command) {
            Repository repository = require(repositoryId);
            Map<String, String> target = TESTS.equals(command.branch()) ? repository.tests : repository.main;
            apply(target, command);
            String sha = nextSha(command.branch());
            repository.trees.put(sha, Map.copyOf(target));
            if (TESTS.equals(command.branch())) {
                repository.testsSha = sha;
            } else {
                repository.mainSha = sha;
            }
            return new CommitResult(sha, command.branch(), NOW);
        }

        @Override
        public void ensureBranch(GitCourseConfig config, String repositoryId, String branch, String sourceBranch) {
            Repository repository = require(repositoryId);
            if (TESTS.equals(branch) && repository.tests.isEmpty()) {
                repository.tests.putAll(repository.main);
                repository.testsSha = nextSha(TESTS);
                repository.trees.put(repository.testsSha, Map.copyOf(repository.tests));
            }
        }

        @Override
        public boolean supportsPreparedRefUpdate() {
            return true;
        }

        @Override
        public PreparedCommit prepareCommit(GitCourseConfig config, String repositoryId, String baseRef,
                CommitCommand command) {
            Repository repository = require(repositoryId);
            Map<String, String> target = new LinkedHashMap<>(
                    TESTS.equals(command.branch()) ? repository.tests : repository.main);
            apply(target, command);
            String sha = nextSha(command.branch());
            prepared.put(sha, new PreparedTree(command.branch(), Map.copyOf(target)));
            return new PreparedCommit(sha, baseRef);
        }

        @Override
        public CommitResult updateRefCas(GitCourseConfig config, String repositoryId, String branch,
                String expectedOldSha, String newSha) {
            Repository repository = require(repositoryId);
            String current = TESTS.equals(branch) ? repository.testsSha : repository.mainSha;
            if (expectedOldSha != null && !expectedOldSha.equals(current)) {
                throw new RepositoryConflictException("The branch " + branch + " moved from the expected base");
            }
            PreparedTree tree = prepared.remove(newSha);
            if (tree == null) {
                throw new RepositoryConflictException("The prepared commit " + newSha + " is unknown");
            }
            if (TESTS.equals(branch)) {
                repository.tests.clear();
                repository.tests.putAll(tree.files());
                repository.testsSha = newSha;
            } else {
                repository.main.clear();
                repository.main.putAll(tree.files());
                repository.mainSha = newSha;
            }
            repository.trees.put(newSha, tree.files());
            return new CommitResult(newSha, branch, NOW);
        }

        @Override
        public List<WorkspaceFile> getFiles(GitCourseConfig config, String repositoryId, String ref,
                boolean includeTestArtifacts) {
            return getRepositoryFiles(config, repositoryId, ref);
        }

        private Repository require(String repositoryId) {
            Repository repository = repositories.get(repositoryId);
            if (repository == null) {
                throw new ProviderNotFoundException("No repository " + repositoryId);
            }
            return repository;
        }

        private static void apply(Map<String, String> target, CommitCommand command) {
            if (command.files() != null) {
                command.files().forEach(file -> target.put(file.path(), file.content()));
            }
            if (command.deletedPaths() != null) {
                command.deletedPaths().forEach(target::remove);
            }
        }

        private String nextSha(String branch) {
            sequence++;
            return branch + "-sha-" + sequence;
        }

        private static final class Repository {
            private final Map<String, String> main = new LinkedHashMap<>();
            private final Map<String, String> tests = new LinkedHashMap<>();
            private final Map<String, Map<String, String>> trees = new LinkedHashMap<>();
            private String mainSha;
            private String testsSha;
        }

        private record PreparedTree(String branch, Map<String, String> files) {
        }

        @Override
        public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig config,
                CreateWorkspaceCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig destinationConfig,
                OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
                CreateWorkspaceCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig config, CreateWorkspaceCommand command,
                WorkspaceRepository repository, String templateCommitSha) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceRepository createTemplateRepository(GitCourseConfig config, CreateTemplateCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig config, String repositoryName) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CommitResult commitToPlatformRepository(GitCourseConfig config, String repositoryId, String branch,
                List<WorkspaceFile> files, String message) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<CommitSummary> getCommitHistory(GitCourseConfig config, String repositoryId, String ref,
                int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public WorkspaceGitStatus checkStatus(GitCourseConfig config) {
            throw new UnsupportedOperationException();
        }
    }
}

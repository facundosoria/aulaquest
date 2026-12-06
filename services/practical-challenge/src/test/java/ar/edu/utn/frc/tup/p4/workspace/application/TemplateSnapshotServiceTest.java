package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.support.FakeTemplateProvider;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TemplateSnapshotServiceTest {

    private static final String BASE = "org/base-template";
    private static final String GENERATED = "https://git.test/org/challenge-1-template";
    private static final String PIN = "1111111111111111111111111111111111111111";
    private static final String HEAD_A = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String HEAD_B = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private static final String TREE = "9fceb02d0ae598e95dc970b74767f19372d61af8";
    private static final String COHORT = "22222222-2222-2222-2222-222222222222";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID OTHER_ORGANIZATION = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final OrganizationGitRepositoryConfig GLOBAL_CONFIG =
            new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "global-org",
                    java.net.URI.create("https://api.github.com"), 42L);

    private FakeTemplateProvider provider;
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;
    private OrganizationAccess organizationAccess;
    private PracticalChallengeCatalog catalog;
    private PracticalChallengeJpaRepository challengeRepository;
    private WorkspaceGitProperties gitProperties;
    private TemplateSnapshotProperties snapshotProperties;
    private BoundedLoadingCacheTest.MutableClock clock;
    private TemplateSnapshotService service;
    private WorkspaceService workspaceService;

    @BeforeEach
    void setUp() {
        provider = new FakeTemplateProvider();
        organizationGitRepositoryConfigPort = mock(OrganizationGitRepositoryConfigPort.class);
        catalog = mock(PracticalChallengeCatalog.class);
        challengeRepository = mock(PracticalChallengeJpaRepository.class);
        clock = new BoundedLoadingCacheTest.MutableClock();
        gitProperties = new WorkspaceGitProperties();
        gitProperties.getGithub().setOrganization("org");
        gitProperties.getGithub().setBaseTemplateRepository(BASE);
        gitProperties.getGithub().setBaseTemplateCommitSha(PIN);
        snapshotProperties = new TemplateSnapshotProperties();
        buildServices("");
    }

    private void buildServices(String editorRoot) {
        gitProperties.setEditorRoot(editorRoot);
        WorkspaceRetryPolicy retryPolicy = new WorkspaceRetryPolicy(0, millis -> { }, () -> 0L);
        GitProviderFactory factory = new GitProviderFactory(List.of(provider));
        workspaceService = new WorkspaceService(factory,
                mock(ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort.class),
                new WorkspaceAttemptGuard(gitProperties), gitProperties, retryPolicy,
                mock(AttemptJpaRepository.class), challengeRepository,
                mock(EventPublisher.class), new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(TeachingCourseAccessPolicy.class),
                mock(ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy.class),
                new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(
                        List.of(new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule())),
                mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator.class),
                mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader.class),
                mock(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard.class),
                mock(ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider.class));
        workspaceService.setOrganizationGitRepositoryConfigPort(organizationGitRepositoryConfigPort);
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(GLOBAL_CONFIG);
        service = new TemplateSnapshotService(workspaceService, gitProperties,
                new BaseTemplateResolver(), catalog, snapshotProperties, clock);
        organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION);
        service.setOrganizationAccess(organizationAccess);
    }

    private void seedTemplate(String repository, String ref, List<WorkspaceFile> publicFiles,
            List<WorkspaceFile> hiddenFiles) {
        provider.seedFiles(repository, ref, publicFiles);
        provider.seedTests(repository, hiddenFiles);
    }

    private static List<WorkspaceFile> rootLayoutPublic() {
        return List.of(new WorkspaceFile("README.md", "# Statement"), new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
    }

    private static List<WorkspaceFile> hidden() {
        return List.of(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class H {}"),
                new WorkspaceFile("grading.yml", "version: 1"));
    }

    private void givenGeneratedChallenge() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1").organizationId(ORGANIZATION)
                .courseId("course-1").userCreatorId("professor-1")
                .repositoryUrl(GENERATED).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
    }

    @Test
    void theSnapshotEqualsWhatTemplateFilesReturnsForAFreshlyGeneratedRepository() {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        seedTemplate(GENERATED, "main", rootLayoutPublic(), hidden());
        givenGeneratedChallenge();

        TemplateSnapshot snapshot = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base(BASE, PIN));

        List<WorkspaceFile> generated = workspaceService.getTemplateFiles("challenge-1", "professor-1", "main");
        assertThat(snapshot.files()).isEqualTo(generated);
        assertThat(snapshot.files()).extracting(WorkspaceFile::path).contains("README.md", "pom.xml")
                .anyMatch(path -> path.contains("hidden/HiddenTest.java"));
        assertThat(snapshot.snapshotId()).isEqualTo(PIN);
        assertThat(snapshot.baseRepository()).isEqualTo(BASE);
        assertThat(snapshot.treeSha()).isEqualTo(TREE);
    }

    @Test
    void theSnapshotEqualsTemplateFilesForTheLegacyEditorRootLayoutToo() {
        List<WorkspaceFile> legacyPublic = List.of(new WorkspaceFile("template/consigna.md", "# Statement"),
                new WorkspaceFile("template/starter/Main.java", "class Main {}"));
        List<WorkspaceFile> legacyHidden = List.of(
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class H {}"),
                new WorkspaceFile("grading.yml", "version: 1"));
        buildServices("template");
        seedTemplate(BASE, PIN, legacyPublic, legacyHidden);
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        seedTemplate(GENERATED, "main", legacyPublic, legacyHidden);
        givenGeneratedChallenge();

        TemplateSnapshot snapshot = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base(BASE, PIN));

        assertThat(snapshot.files())
                .isEqualTo(workspaceService.getTemplateFiles("challenge-1", "professor-1", "main"));
        assertThat(snapshot.files()).extracting(WorkspaceFile::path).contains("template/consigna.md");
    }

    @Test
    void aSecondCallIsServedFromTheCacheWithoutReadingTheProvider() {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        ResolvedBaseTemplate base = base(BASE, PIN);

        TemplateSnapshot first = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);
        int fileReads = provider.fileReads.get();
        int testsReads = provider.testsReads.get();
        int resolutions = provider.refResolutions.get();
        TemplateSnapshot second = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);

        assertThat(second).isSameAs(first);
        assertThat(provider.fileReads).hasValue(fileReads);
        assertThat(provider.testsReads).hasValue(testsReads);
        assertThat(provider.refResolutions).hasValue(resolutions);
    }

    @Test
    void anExplicitResourceTenantNeverDerivesTheIntegrationFromTheRequestContext() {
        when(organizationAccess.currentPersonOrganization()).thenReturn(OTHER_ORGANIZATION);
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        ChallengeTypeEntity entity = ChallengeTypeEntity.builder()
                .templateRepositoryUrl(BASE).templateVersionCommitSha(PIN).build();

        service.snapshotForChallengeType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, entity,
                ProgrammingLanguage.JAVA, ORGANIZATION);

        verify(organizationGitRepositoryConfigPort).resolve(ORGANIZATION);
        verify(organizationGitRepositoryConfigPort, never()).resolve(OTHER_ORGANIZATION);
    }

    @Test
    void anotherOrganizationNeverReusesTheSnapshotLoadedForATenant() {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        UUID otherOrganization = UUID.fromString("44444444-4444-4444-4444-444444444444");
        OrganizationGitRepositoryConfig otherConfig = new OrganizationGitRepositoryConfig(
                GitProviderType.GITHUB, "other-org", java.net.URI.create("https://api.github.com"), 43L);
        ResolvedBaseTemplate base = base(BASE, PIN);

        service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);
        int afterFirstTenant = provider.fileReads.get();
        service.snapshotOf(otherOrganization, otherConfig.asCourseConfig(), base);

        assertThat(provider.fileReads.get()).isGreaterThan(afterFirstTenant);
    }

    @Test
    void concurrentOrganizationsOnTheSameInstanceDoNotShareSnapshots() throws Exception {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        UUID otherOrganization = UUID.fromString("55555555-5555-5555-5555-555555555555");
        OrganizationGitRepositoryConfig otherConfig = new OrganizationGitRepositoryConfig(
                GitProviderType.GITHUB, "other-org", java.net.URI.create("https://api.github.com"), 43L);
        ResolvedBaseTemplate base = base(BASE, PIN);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<TemplateSnapshot> a = pool.submit(
                    () -> service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base));
            Future<TemplateSnapshot> b = pool.submit(
                    () -> service.snapshotOf(otherOrganization, otherConfig.asCourseConfig(), base));

            assertThat(a.get(5, TimeUnit.SECONDS).snapshotId()).isEqualTo(PIN);
            assertThat(b.get(5, TimeUnit.SECONDS).snapshotId()).isEqualTo(PIN);
            assertThat(provider.fileReads.get()).isGreaterThanOrEqualTo(2);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentCallsShareASingleProviderRead() throws Exception {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        provider.gate = new java.util.concurrent.CountDownLatch(1);
        ResolvedBaseTemplate base = base(BASE, PIN);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<TemplateSnapshot>> results = new ArrayList<>();
            results.add(pool.submit(() -> service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base)));
            assertThat(provider.readStarted.await(5, TimeUnit.SECONDS)).isTrue();
            for (int caller = 0; caller < 5; caller++) {
                results.add(pool.submit(() -> service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base)));
            }
            provider.gate.countDown();

            TemplateSnapshot first = results.get(0).get(5, TimeUnit.SECONDS);
            for (Future<TemplateSnapshot> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isSameAs(first);
            }
            assertThat(provider.fileReads).hasValue(1);
            assertThat(provider.testsReads).hasValue(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aFailedLoadIsNotCached() {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        provider.failingReads.set(1);
        ResolvedBaseTemplate base = base(BASE, PIN);

        assertThatThrownBy(() -> service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base))
                .isInstanceOf(ProviderClientException.class);
        TemplateSnapshot recovered = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);

        assertThat(recovered.files()).isNotEmpty();
        assertThat(provider.fileReads).hasValue(2);
    }

    @Test
    void anUnpinnedBaseResolvesItsHeadOncePerTtlAndTheSnapshotIdIsThatCommit() {
        seedTemplate(BASE, HEAD_A, rootLayoutPublic(), hidden());
        seedTemplate(BASE, HEAD_B, List.of(new WorkspaceFile("README.md", "# Newer")), hidden());
        provider.seedRef(BASE, "main", new ResolvedGitRef(HEAD_A, TREE));
        provider.seedRef(BASE, HEAD_A, new ResolvedGitRef(HEAD_A, TREE));
        provider.seedRef(BASE, HEAD_B, new ResolvedGitRef(HEAD_B, "cccccccccccccccccccccccccccccccccccccccc"));
        ResolvedBaseTemplate base = base(BASE, null);

        TemplateSnapshot first = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);
        provider.seedRef(BASE, "main", new ResolvedGitRef(HEAD_B, "cccccccccccccccccccccccccccccccccccccccc"));
        clock.advance(Duration.ofSeconds(59));
        TemplateSnapshot withinTtl = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);
        clock.advance(Duration.ofSeconds(2));
        TemplateSnapshot afterTtl = service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base);

        assertThat(first.snapshotId()).isEqualTo(HEAD_A);
        assertThat(withinTtl).isSameAs(first);
        assertThat(afterTtl.snapshotId()).isEqualTo(HEAD_B);
        assertThat(afterTtl.files()).extracting(WorkspaceFile::content).contains("# Newer");
    }

    @Test
    void theCacheIsBoundedByTheConfiguredNumberOfEntries() {
        snapshotProperties.setMaxEntries(1);
        buildServices("");
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedFiles("org/other", PIN, rootLayoutPublic());
        provider.seedTests("org/other", hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));
        provider.seedRef("org/other", PIN, new ResolvedGitRef(PIN, TREE));

        service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base(BASE, PIN));
        service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base("org/other", PIN));
        int reads = provider.fileReads.get();
        service.snapshotOf(ORGANIZATION, GLOBAL_CONFIG.asCourseConfig(), base(BASE, PIN));

        assertThat(provider.fileReads.get()).isEqualTo(reads + 1);
    }

    @Test
    void theTypeSpecificTemplateWinsOverTheGlobalBase() {
        ChallengeTypeEntity entity = ChallengeTypeEntity.builder()
                .templateRepositoryUrl("org/type-template").templateVersionCommitSha(HEAD_A).build();
        when(catalog.findType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .thenReturn(Optional.of(entity));
        seedTemplate("org/type-template", HEAD_A, rootLayoutPublic(), hidden());
        provider.seedRef("org/type-template", HEAD_A, new ResolvedGitRef(HEAD_A, TREE));

        TemplateSnapshot snapshot = service.snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, null);

        assertThat(snapshot.baseRepository()).isEqualTo("org/type-template");
        assertThat(snapshot.snapshotId()).isEqualTo(HEAD_A);
    }

    @Test
    void aTypeWithoutCatalogRowFallsBackToTheGlobalBase() {
        when(catalog.findType(any(), any())).thenReturn(Optional.empty());
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));

        TemplateSnapshot snapshot = service.snapshotForType(ChallengeType.SOKOBAN_CODE_GATES, "  ");

        assertThat(snapshot.baseRepository()).isEqualTo(BASE);
        assertThat(provider.lastConfig.organizationOrGroup()).isEqualTo("global-org");
        assertThat(provider.lastConfig.providerType()).isEqualTo(GitProviderType.GITHUB);
    }

    @Test
    void aCohortNeverChangesTheGlobalTemplateConfiguration() {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));

        service.snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, COHORT);

        assertThat(provider.lastConfig).isEqualTo(GLOBAL_CONFIG.asCourseConfig());
    }

    @Test
    void aPreviewWithoutAValidatedPersonContextFailsClosed() {
        when(organizationAccess.currentPersonOrganization()).thenThrow(new ResourceNotFoundException());

        assertThatThrownBy(() -> service.snapshotForType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, "missing"))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(organizationGitRepositoryConfigPort);
    }

    @Test
    void aTypeWithoutRepositoryTemplateIsNotFound() {
        assertThatThrownBy(() -> service.snapshotForType(ChallengeType.CODE_COMPLETION, null))
                .isInstanceOf(TemplateSnapshotNotFoundException.class);
        assertThatThrownBy(() -> service.snapshotForType(ChallengeType.TIMED_HACKATHON, null))
                .isInstanceOf(TemplateSnapshotNotFoundException.class);
    }

    @Test
    void aSupportedWorkspaceTypeResolvesItsRepositoryTemplate() {
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));

        TemplateSnapshot snapshot = service.snapshotForType(ChallengeType.REFACTORING, null);

        assertThat(snapshot.baseRepository()).isEqualTo(BASE);
        assertThat(snapshot.snapshotId()).isEqualTo(PIN);
    }

    @Test
    void aDeploymentWithoutAJavaTemplateSnapshotsTheShippedPair() {
        gitProperties.getGithub().setBaseTemplateRepository(null);
        gitProperties.getGithub().setBaseTemplateCommitSha(null);
        String shippedRepository = "Plataforma-Unificada-TPI/base-template";
        String shippedCommit = "86517c153624b40b74d6f91773aeaa607a5d26ea";
        seedTemplate(shippedRepository, shippedCommit, rootLayoutPublic(), hidden());
        provider.seedRef(shippedRepository, shippedCommit, new ResolvedGitRef(shippedCommit, TREE));

        TemplateSnapshot snapshot = service.snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, null);

        assertThat(snapshot.baseRepository()).isEqualTo(shippedRepository);
        assertThat(snapshot.snapshotId()).isEqualTo(shippedCommit);
    }

    @Test
    void aLanguageWithoutAShippedPinOrADeploymentTemplateIsNotFound() {
        gitProperties.getGithub().setBaseTemplateRepository(null);
        gitProperties.getGithub().setBaseTemplateCommitSha(null);

        assertThatThrownBy(() -> service.snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.TYPESCRIPT, COHORT))
                .isInstanceOf(TemplateSnapshotNotFoundException.class)
                .hasMessageContaining("app.toolchain.typescript.base-template-repository");
    }

    private static ResolvedBaseTemplate base(String repository, String commit) {
        return new ResolvedBaseTemplate(repository, commit);
    }

    @Test
    void aJavascriptSnapshotUsesItsCatalogBaseWithoutReplacingTheJavaSnapshot() {
        String javascriptBase = "org/base-template-javascript";
        when(catalog.findType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVASCRIPT))
                .thenReturn(Optional.of(ChallengeTypeEntity.builder().templateRepositoryUrl(javascriptBase)
                        .templateVersionCommitSha(PIN).build()));
        seedTemplate(javascriptBase, PIN, List.of(new WorkspaceFile("src/index.js", "export const answer = 42;")), List.of());
        provider.seedRef(javascriptBase, PIN, new ResolvedGitRef(PIN, TREE));
        seedTemplate(BASE, PIN, rootLayoutPublic(), hidden());
        provider.seedRef(BASE, PIN, new ResolvedGitRef(PIN, TREE));

        TemplateSnapshot javascript = service.snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVASCRIPT, COHORT);
        TemplateSnapshot java = service.snapshotForType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, COHORT);

        assertThat(javascript.baseRepository()).isEqualTo(javascriptBase);
        assertThat(javascript.files()).extracting(WorkspaceFile::path).contains("src/index.js").doesNotContain("pom.xml");
        assertThat(java.baseRepository()).isEqualTo(BASE);
        assertThat(java.files()).extracting(WorkspaceFile::path).contains("pom.xml");
    }

    @Test
    void aJavaFrontendSnapshotUsesTheSelectedChallengeType() {
        String compositeBase = "org/base-template-java-angular";
        ChallengeTypeEntity compositeType = ChallengeTypeEntity.builder()
                .frontendKind(FrontendKind.ANGULAR)
                .templateRepositoryUrl(compositeBase)
                .templateVersionCommitSha(PIN)
                .build();
        seedTemplate(compositeBase, PIN,
                List.of(new WorkspaceFile("pom.xml", "<project/>"),
                        new WorkspaceFile("frontend/angular.json", "{}")), List.of());
        provider.seedRef(compositeBase, PIN, new ResolvedGitRef(PIN, TREE));

        TemplateSnapshot snapshot = service.snapshotForChallengeType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, compositeType,
                ProgrammingLanguage.JAVA, ORGANIZATION);

        assertThat(snapshot.baseRepository()).isEqualTo(compositeBase);
        assertThat(snapshot.files()).extracting(WorkspaceFile::path)
                .contains("pom.xml", "frontend/angular.json");
    }

    @Test
    void theEditorSnapshotSelectionReadsThePersistedAngularType() {
        String compositeBase = "org/base-template-java-angular";
        ChallengeTypeEntity compositeType = ChallengeTypeEntity.builder()
                .frontendKind(FrontendKind.ANGULAR)
                .templateRepositoryUrl(compositeBase)
                .templateVersionCommitSha(PIN)
                .build();
        when(catalog.findType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA, FrontendKind.ANGULAR))
                .thenReturn(Optional.of(compositeType));
        seedTemplate(compositeBase, PIN,
                List.of(new WorkspaceFile("pom.xml", "<project/>"),
                        new WorkspaceFile("frontend/angular.json", "{}")), List.of());
        provider.seedRef(compositeBase, PIN, new ResolvedGitRef(PIN, TREE));

        TemplateSnapshot snapshot = service.snapshotForType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, FrontendKind.ANGULAR, COHORT);

        assertThat(snapshot.baseRepository()).isEqualTo(compositeBase);
        assertThat(snapshot.files()).extracting(WorkspaceFile::path)
                .contains("pom.xml", "frontend/angular.json");
    }

}

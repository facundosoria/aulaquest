package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PracticalChallengeFastCreateTest {

    private static final String CHALLENGE_ID = "123e4567-e89b-12d3-a456-426614174000";
    private static final String COURSE_ID = "course-1";

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final PracticalChallengeCatalog catalog = mock(PracticalChallengeCatalog.class);
    private final ChallengeEngineClient engineClient = mock(ChallengeEngineClient.class);
    private final EngineStubDataResolver engineStubResolver = mock(EngineStubDataResolver.class);
    private final MotorAuthoringVerificationPort motorAuthoringVerifier = mock(MotorAuthoringVerificationPort.class);
    private final MotorAuthoringContextPort motorAuthoringContext = mock(MotorAuthoringContextPort.class);
    private final GitProviderFactory providerFactory = mock(GitProviderFactory.class);
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort =
            mock(OrganizationGitRepositoryConfigPort.class);
    private final BaseTemplateResolver baseTemplateResolver = mock(BaseTemplateResolver.class);
    private final WorkspaceGitProperties gitProperties = new WorkspaceGitProperties();
    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final RepositoryNamingService namingService = mock(RepositoryNamingService.class);
    private final ProfessorIdentityProvider professorIdentityProvider = mock(ProfessorIdentityProvider.class);

    private final ChallengeProvisioningDispatcher dispatcher = mock(ChallengeProvisioningDispatcher.class);
    private final ChallengeProvisioningService provisioningService = mock(ChallengeProvisioningService.class);
    private final ChallengeAccessPolicy accessPolicy =
            new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class)));

    private final PracticalChallengeService service = new PracticalChallengeService(repository, catalog, engineClient,
            engineStubResolver, motorAuthoringVerifier, motorAuthoringContext, organizationGitRepositoryConfigPort,
            baseTemplateResolver, gitProperties, workspaceService, namingService, professorIdentityProvider,
            new ChallengeLanguagePolicy(
                    new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(
                            java.util.List.of(new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule()))),
            new ChallengeCompositionAvailability(
                    (ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort) null,
                    ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.none(), null, null),
            dispatcher, provisioningService, accessPolicy,
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
            mock(PoolVariantEvaluationConfigCopier.class));

    private final OrganizationGitRepositoryConfig globalConfig =
            new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                    java.net.URI.create("https://api.github.com"), 42L);

    @BeforeEach
    void setUp() {
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any()))
                .thenReturn("add-two-numbers-professor-login");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .thenReturn(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1")
                        .profile(ProfileEntity.builder().language(LanguageEntity.builder().id("java").name("JAVA")
                                .build()).build()).build());
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(globalConfig);
        when(baseTemplateResolver.resolve(null, null, null, null, ProgrammingLanguage.JAVA))
                .thenReturn(new ResolvedBaseTemplate("https://git.test/org/base-template", null));
        when(engineStubResolver.resolveOrThrow(CHALLENGE_ID)).thenReturn(StubEngineChallengeEntity.builder()
                .id(CHALLENGE_ID).title("Add two numbers").difficulty(Difficulty.BASIC).build());
    }

    @Test
    void theTheCreationOnlyInsertsTheRowAndQueuesTheJob() {

        PracticalChallengeResponse response = service.create(request(), "professor-1");

        verifyNoInteractions(providerFactory);
        verify(repository).save(any(PracticalChallengeEntity.class));
        verify(dispatcher).submitAfterCommit(CHALLENGE_ID);
        assertThat(response.getProvisioningStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(response.getProvisioningErrorCode()).isNull();
        assertThat(response.getRepositoryUrl()).isNull();
        assertThat(response.getVersionCommitSha()).isNull();
        assertThat(response.getTitle()).isEqualTo("Add two numbers");
    }

    @Test
    void creationResolvesTheCatalogEntryForTheSelectedFrontend() {
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR)).thenReturn(ChallengeTypeEntity.builder().id("java-algorithms-angular-v1")
                        .frontendKind(FrontendKind.ANGULAR)
                        .profile(ProfileEntity.builder().language(LanguageEntity.builder().id("java").name("JAVA")
                                .build()).build()).build());

        PracticalChallengeResponse response = service.create(requestWithFrontend(), "professor-1");

        verify(catalog).resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR);
        assertThat(response.getFrontendKind()).isEqualTo(FrontendKind.ANGULAR);
    }

    @Test
    void creationRefusesAFrontendTheStackCannotComposeBeforeAnySideEffect() {
        PracticalChallengeService strict = new PracticalChallengeService(repository, catalog, engineClient,
                engineStubResolver, motorAuthoringVerifier, motorAuthoringContext, organizationGitRepositoryConfigPort,
                baseTemplateResolver, gitProperties, workspaceService, namingService, professorIdentityProvider,
                new ChallengeLanguagePolicy(
                        new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(java.util.List.of(
                                new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule()))),
                new ChallengeCompositionAvailability(
                        (ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort)
                                language -> java.util.List.of(FrontendKind.NONE),
                        ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.none(), null, null),
                dispatcher, provisioningService, accessPolicy,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(PoolVariantEvaluationConfigCopier.class));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> strict.create(requestWithFrontend(), "professor-1"))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException.class)
                .satisfies(failure -> assertThat(((ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException) failure)
                        .code()).isEqualTo(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode
                                .FRONTEND_KIND_UNAVAILABLE));
        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).save(any());
        org.mockito.Mockito.verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void theTheInsertedRowCarriesTheDeterministicRepositoryName() {

        service.create(request(), "professor-1");

        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getProvisioningStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(saved.getRepositoryUrl()).isEqualTo("org/add-two-numbers-professor-login");
        assertThat(saved.getRepositorySlug()).isEqualTo("add-two-numbers-professor-login");
        assertThat(saved.getVersionCommitSha()).isNull();
        assertThat(saved.getProvisioningAttempts()).isZero();
        assertThat(saved.getProvisioningUpdatedAt()).isNotNull();
    }

    @Test
    void theAnIdempotentReplayNeverProvisionsTwice() {
        PracticalChallengeEntity existing = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeType(catalogType())
                .userCreatorId("professor-1")
                .repositoryUrl("org/challenge-1-template")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .creationDatetime(java.time.Instant.now())
                .build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(existing));
        when(catalog.typeOf(any())).thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);

        PracticalChallengeResponse response = service.create(request(), "professor-1");

        verifyNoInteractions(providerFactory);
        verify(dispatcher, never()).submitAfterCommit(any());
        assertThat(response.getProvisioningStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(response.getFrontendKind()).isEqualTo(FrontendKind.NONE);
    }

    @Test
    void replayPreservesThePersistedFrontendWithoutQueuingAnotherRepository() {
        ChallengeTypeEntity persistedType = ChallengeTypeEntity.builder()
                .id("java-algorithms-angular-v1").profile(catalogType().getProfile())
                .frontendKind(FrontendKind.ANGULAR).build();
        PracticalChallengeEntity existing = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).challengeType(persistedType).userCreatorId("professor-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.READY)
                .creationDatetime(java.time.Instant.now()).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(existing));
        when(catalog.typeOf(any())).thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        PracticalChallengeRequest replay = request();
        replay.setFrontendKind(FrontendKind.NONE);

        PracticalChallengeResponse response = service.create(replay, "professor-1");

        assertThat(response.getFrontendKind()).isEqualTo(FrontendKind.ANGULAR);
        assertThat(existing.getChallengeType().getFrontendKind()).isEqualTo(FrontendKind.ANGULAR);
        verify(repository, never()).save(any());
        verifyNoInteractions(dispatcher, providerFactory, motorAuthoringVerifier);
    }

    @Test
    void creationRefusesTheStaticFrontendBeforeAnySideEffectEvenWhenTheStackComposesIt() {
        PracticalChallengeService composing = new PracticalChallengeService(repository, catalog, engineClient,
                engineStubResolver, motorAuthoringVerifier, motorAuthoringContext, organizationGitRepositoryConfigPort,
                baseTemplateResolver, gitProperties, workspaceService, namingService, professorIdentityProvider,
                new ChallengeLanguagePolicy(
                        new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(java.util.List.of(
                                new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule()))),
                new ChallengeCompositionAvailability(
                        (ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort)
                                language -> java.util.List.of(FrontendKind.values()),
                        ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties.none(), null, null),
                dispatcher, provisioningService, accessPolicy,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(PoolVariantEvaluationConfigCopier.class));
        PracticalChallengeRequest request = requestWithFrontend();
        request.setFrontendKind(FrontendKind.STATIC);

        for (PracticalChallengeService creator : java.util.List.of(service, composing)) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> creator.create(request, "professor-1"))
                    .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException.class)
                    .hasMessage("The frontend_kind 'STATIC' is no longer offered for new challenges")
                    .satisfies(failure -> assertThat(((ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException) failure)
                            .code()).isEqualTo(ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode
                                    .FRONTEND_KIND_UNAVAILABLE));
        }
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void aStoredStaticChallengeIsStillAnsweredByItsReplay() {
        ChallengeTypeEntity persistedType = ChallengeTypeEntity.builder()
                .id("java-algorithms-static-v1").profile(catalogType().getProfile())
                .frontendKind(FrontendKind.STATIC).build();
        PracticalChallengeEntity existing = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID).challengeType(persistedType).userCreatorId("professor-1")
                .repositoryUrl("org/challenge-1-template").provisioningStatus(ProvisioningStatus.READY)
                .creationDatetime(java.time.Instant.now()).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(existing));
        when(catalog.typeOf(any())).thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        PracticalChallengeRequest replay = requestWithFrontend();
        replay.setFrontendKind(FrontendKind.STATIC);

        PracticalChallengeResponse response = service.create(replay, "professor-1");

        assertThat(response.getFrontendKind()).isEqualTo(FrontendKind.STATIC);
        verify(repository, never()).save(any());
        verifyNoInteractions(dispatcher);
    }

    private PracticalChallengeEntity savedChallenge() {
        org.mockito.ArgumentCaptor<PracticalChallengeEntity> captor =
                org.mockito.ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private static ChallengeTypeEntity catalogType() {
        return ChallengeTypeEntity.builder()
                .id("java-algorithms-auto-tests-v1")
                .profile(ProfileEntity.builder()
                        .language(LanguageEntity.builder().id("java").name("JAVA").build())
                        .build())
                .build();
    }

    private PracticalChallengeRequest request() {
        return new PracticalChallengeRequest(CHALLENGE_ID, "Add two numbers",
                "Read two numbers and print their sum.", Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA, COURSE_ID);
    }

    private PracticalChallengeRequest requestWithFrontend() {
        return PracticalChallengeRequest.builder()
                .challengeId(CHALLENGE_ID)
                .title("Add two numbers")
                .statement("Read two numbers and print their sum.")
                .difficulty(Difficulty.BASIC)
                .type(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS)
                .language(ProgrammingLanguage.JAVA)
                .frontendKind(FrontendKind.ANGULAR)
                .courseId(COURSE_ID)
                .build();
    }
}

package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Creation persists, validates and freezes the execution composition without touching the legacy shape. */
class PracticalChallengeCompositionTest {

    private static final String CHALLENGE_ID = "123e4567-e89b-12d3-a456-426614174000";

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final PracticalChallengeCatalog catalog = mock(PracticalChallengeCatalog.class);
    private final ChallengeEngineClient engineClient = mock(ChallengeEngineClient.class);
    private final EngineStubDataResolver engineStubResolver = mock(EngineStubDataResolver.class);
    private final OrganizationGitRepositoryConfigPort globalConfigPort = mock(OrganizationGitRepositoryConfigPort.class);
    private final RepositoryNamingService namingService = mock(RepositoryNamingService.class);
    private final ProfessorIdentityProvider professorIdentityProvider = mock(ProfessorIdentityProvider.class);
    private final ChallengeProvisioningDispatcher dispatcher = mock(ChallengeProvisioningDispatcher.class);

    private final PracticalChallengeService service = new PracticalChallengeService(repository, catalog,
            engineClient, engineStubResolver, mock(MotorAuthoringVerificationPort.class),
            mock(MotorAuthoringContextPort.class), globalConfigPort, mock(BaseTemplateResolver.class),
            new WorkspaceGitProperties(), mock(WorkspaceService.class),
            namingService, professorIdentityProvider,
            new ChallengeLanguagePolicy(new ToolchainRegistry(
                    List.of(new JavaToolchainModule(), new JavaScriptToolchainModule()),
                    ToolchainProperties.from(new MockEnvironment()
                            .withProperty("app.toolchain.javascript.enabled", "true")))),
            new ChallengeCompositionAvailability((FrontendStackAvailabilityPort) null, ToolchainProperties.none(),
                    null, null),
            dispatcher, mock(ChallengeProvisioningService.class), mock(ChallengeAccessPolicy.class),
            new org.springframework.transaction.support.TransactionTemplate(
                    mock(org.springframework.transaction.PlatformTransactionManager.class)),
            mock(PoolVariantEvaluationConfigCopier.class));

    @BeforeEach
    void setUp() {
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-professor-login");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVASCRIPT))
                .thenReturn(typeOf("javascript-algorithms-v1", ProgrammingLanguage.JAVASCRIPT));
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .thenReturn(typeOf("java-algorithms-v1", ProgrammingLanguage.JAVA));
        when(globalConfigPort.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                URI.create("https://api.github.com"), 42L));
        when(engineStubResolver.resolveOrThrow(CHALLENGE_ID)).thenReturn(StubEngineChallengeEntity.builder()
                .id(CHALLENGE_ID).title("Add").difficulty(Difficulty.BASIC).build());
    }

    @Test
    void anExplicitFunctionIsPersistedWithItsVersionAndEchoedInTheResponse() {
        PracticalChallengeResponse response = service.create(
                request(ProgrammingLanguage.JAVASCRIPT, 1, ExecutionFunction.FRONTEND), "professor-1");

        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getCompositionVersion()).isEqualTo(1);
        assertThat(saved.getExecutionFunction()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(response.getCompositionVersion()).isEqualTo(1);
        assertThat(response.getExecutionFunction()).isEqualTo(ExecutionFunction.FRONTEND);
        assertThat(response.getFrontendKind()).isEqualTo(FrontendKind.NONE);
        assertThat(response.getProvisioningStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
    }

    @Test
    void aLegacyRequestStoresNothingAndAssumesNoFunction() {
        PracticalChallengeResponse response = service.create(
                request(ProgrammingLanguage.JAVASCRIPT, null, null), "professor-1");

        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getCompositionVersion()).isNull();
        assertThat(saved.getExecutionFunction()).isNull();
        assertThat(response.getCompositionVersion()).isNull();
        assertThat(response.getExecutionFunction()).isNull();
    }

    @Test
    void aJavaChallengeCarriesTheVersionButNoFunction() {
        service.create(request(ProgrammingLanguage.JAVA, 1, null), "professor-1");

        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getCompositionVersion()).isEqualTo(1);
        assertThat(saved.getExecutionFunction()).isNull();
    }

    @Test
    void anInconsistentRequestIsRefusedBeforeAnySideEffect() {
        assertThatThrownBy(() -> service.create(
                request(ProgrammingLanguage.JAVASCRIPT, 1, null), "professor-1"))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.EXECUTION_FUNCTION_REQUIRED));
        assertThatThrownBy(() -> service.create(
                request(ProgrammingLanguage.JAVA, 1, ExecutionFunction.BACKEND), "professor-1"))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.EXECUTION_FUNCTION_NOT_APPLICABLE));

        verifyNoInteractions(engineClient, dispatcher);
        verify(repository, never()).save(any());
    }

    @Test
    void h2PersistenceIsRefusedBeforeAnySideEffectWhileNoVerifiedTemplateExists() {
        PracticalChallengeRequest java = request(ProgrammingLanguage.JAVA, 1, null);
        java.setPersistenceKind(ar.edu.utn.frc.tup.p4.enums.PersistenceKind.H2);

        assertThatThrownBy(() -> service.create(java, "professor-1"))
                .isInstanceOfSatisfying(CompositionException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(PracticalErrorCode.PERSISTENCE_KIND_UNAVAILABLE);
                    assertThat(failure.getMessage()).contains("H2", "template");
                });

        verifyNoInteractions(engineClient, dispatcher);
        verify(repository, never()).save(any());
    }

    @Test
    void replayingAPublishedChallengeWithAnotherFunctionIsAConflictAndWritesNothing() {
        PracticalChallengeEntity published = publishedWith(1, ExecutionFunction.BACKEND);
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(published));

        assertThatThrownBy(() -> service.create(
                request(ProgrammingLanguage.JAVASCRIPT, 1, ExecutionFunction.FRONTEND), "professor-1"))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.COMPOSITION_CONFLICT));

        assertThat(published.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
        verify(repository, never()).save(any());
        verifyNoInteractions(dispatcher);
    }

    @Test
    void aLegacyReplayOfAPublishedChallengeReturnsItsFrozenCompositionUntouched() {
        PracticalChallengeEntity published = publishedWith(1, ExecutionFunction.BACKEND);
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(published));
        when(catalog.typeOf(any())).thenReturn(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);

        PracticalChallengeResponse response = service.create(
                request(ProgrammingLanguage.JAVASCRIPT, null, null), "professor-1");

        assertThat(response.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
        assertThat(response.getCompositionVersion()).isEqualTo(1);
        verify(repository, never()).save(any());
    }

    @Test
    void editingTheStatementNeverChangesAPublishedComposition() {
        PracticalChallengeEntity published = publishedWith(1, ExecutionFunction.BACKEND);

        published.updateStatement("A new statement");

        assertThat(published.getStatement()).isEqualTo("A new statement");
        assertThat(published.getCompositionVersion()).isEqualTo(1);
        assertThat(published.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
    }

    private PracticalChallengeEntity savedChallenge() {
        ArgumentCaptor<PracticalChallengeEntity> captor = ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private static PracticalChallengeEntity publishedWith(Integer version, ExecutionFunction function) {
        ChallengeTypeEntity type = typeOf("javascript-algorithms-v1", ProgrammingLanguage.JAVASCRIPT);
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).challengeType(type).userCreatorId("professor-1")
                .repositoryUrl("org/challenge").provisioningStatus(ProvisioningStatus.READY)
                .creationDatetime(Instant.now()).compositionVersion(version).executionFunction(function).build();
    }

    // The catalog always stores the profile of the language next to the type: a row without it does not exist.
    private static ChallengeTypeEntity typeOf(String id, ProgrammingLanguage language) {
        return ChallengeTypeEntity.builder().id(id)
                .profile(ProfileEntity.builder().language(LanguageEntity.builder()
                        .id(language.name().toLowerCase(java.util.Locale.ROOT))
                        .name(language.name()).build()).build()).build();
    }

    private static PracticalChallengeRequest request(ProgrammingLanguage language, Integer version,
            ExecutionFunction function) {
        return PracticalChallengeRequest.builder().challengeId(CHALLENGE_ID).title("Add").statement("Sum them.")
                .difficulty(Difficulty.BASIC).type(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS)
                .language(language).courseId("course-1").compositionVersion(version).executionFunction(function)
                .build();
    }
}

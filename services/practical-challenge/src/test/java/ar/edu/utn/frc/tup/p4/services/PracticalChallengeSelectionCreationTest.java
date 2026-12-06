package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TypeScriptToolchainModule;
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
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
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

/** Creation consults the authoritative resolver, so the fields sent beside a selection cannot disagree with it. */
class PracticalChallengeSelectionCreationTest {

    private static final String CHALLENGE_ID = "123e4567-e89b-12d3-a456-426614174000";
    private static final ChallengeType ALGORITHMS = ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS;

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final PracticalChallengeCatalog catalog = mock(PracticalChallengeCatalog.class);
    private final ChallengeEngineClient engineClient = mock(ChallengeEngineClient.class);
    private final EngineStubDataResolver engineStubResolver = mock(EngineStubDataResolver.class);
    private final OrganizationGitRepositoryConfigPort globalConfigPort = mock(OrganizationGitRepositoryConfigPort.class);
    private final RepositoryNamingService namingService = mock(RepositoryNamingService.class);
    private final ProfessorIdentityProvider professorIdentityProvider = mock(ProfessorIdentityProvider.class);
    private final ChallengeProvisioningDispatcher dispatcher = mock(ChallengeProvisioningDispatcher.class);

    private PracticalChallengeService service;

    @BeforeEach
    void setUp() {
        service = serviceOver(TechnologySelectionResolverTest.fullDeployment(), false);
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-professor-login");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(catalog.resolveType(any(), any())).thenAnswer(call -> typeOf(call.getArgument(1)));
        when(catalog.resolveType(any(), any(), any())).thenAnswer(call -> typeOf(call.getArgument(1)));
        when(globalConfigPort.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                URI.create("https://api.github.com"), 42L));
        when(engineStubResolver.resolveOrThrow(CHALLENGE_ID)).thenReturn(StubEngineChallengeEntity.builder()
                .id(CHALLENGE_ID).title("Add").difficulty(Difficulty.BASIC).build());
    }

    private PracticalChallengeService serviceOver(MockEnvironment environment, boolean sqlOn) {
        ToolchainProperties properties = ToolchainProperties.from(environment);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()), properties);
        SqlFeature sql = SqlFeature.disabled();
        if (sqlOn) {
            sql = mock(SqlFeature.class);
            when(sql.isEnabled()).thenReturn(true);
        }
        WorkspaceGitProperties git = new WorkspaceGitProperties();
        git.getGithub().setBaseTemplateRepository("org/base-template");
        git.getGithub().setBaseTemplateCommitSha("a".repeat(40));
        PracticalChallengeService created = new PracticalChallengeService(repository, catalog, engineClient,
                engineStubResolver, mock(MotorAuthoringVerificationPort.class),
                mock(MotorAuthoringContextPort.class), globalConfigPort, mock(BaseTemplateResolver.class), git,
                mock(WorkspaceService.class), namingService,
                professorIdentityProvider, new ChallengeLanguagePolicy(registry, sql),
                new ChallengeCompositionAvailability(TechnologySelectionResolverTest.ALL_FRONTENDS, properties,
                        null, git),
                dispatcher, mock(ChallengeProvisioningService.class), mock(ChallengeAccessPolicy.class),
                new org.springframework.transaction.support.TransactionTemplate(
                        mock(org.springframework.transaction.PlatformTransactionManager.class)),
                mock(PoolVariantEvaluationConfigCopier.class));
        created.setTechnologySelectionResolver(TechnologySelectionResolverTest.resolverOver(environment, sqlOn));
        return created;
    }

    @Test
    void aCodeInlineJavaScriptSelectionIsCreatedWithoutAnExecutionFunction() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            PracticalChallengeResponse response = service.create(
                    inlineRequest(type, List.of("javascript"), null), "professor-1");

            assertThat(response.getExecutionFunction()).isNull();
            verify(catalog).resolveType(type, ProgrammingLanguage.JAVASCRIPT);
        }
        ArgumentCaptor<PracticalChallengeEntity> captor = ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(saved -> {
            assertThat(saved.getCompositionVersion()).isEqualTo(1);
            assertThat(saved.getExecutionFunction()).isNull();
            assertThat(saved.getPersistenceKind()).isNull();
        });
    }

    @Test
    void aVpcrJavaScriptSelectionIsCreatedWithoutAnExecutionFunction() {
        PracticalChallengeRequest request = inlineRequest(ChallengeType.VIRTUAL_PEER_CODE_REVIEW,
                List.of("javascript"), null);

        PracticalChallengeResponse response = service.create(request, "professor-1");

        assertThat(response.getExecutionFunction()).isNull();
        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getCompositionVersion()).isEqualTo(1);
        assertThat(saved.getExecutionFunction()).isNull();
        verify(catalog).resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, ProgrammingLanguage.JAVASCRIPT);
    }

    @Test
    void aCodeInlineSqlSelectionKeepsItsTypeInsteadOfBecomingASqlQuery() {
        PracticalChallengeService withSql = serviceOver(TechnologySelectionResolverTest.fullDeployment(), true);

        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            withSql.create(inlineRequest(type, List.of("sql-query"), null), "professor-1");

            verify(catalog).resolveType(type, ProgrammingLanguage.SQL);
        }
        verify(catalog, never()).resolveType(ChallengeType.SQL_QUERY, ProgrammingLanguage.SQL);
    }

    @Test
    void aCodeInlineSelectionThatIsNotOneStandaloneLanguageOrSendsAFunctionIsRefused() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            for (List<String> selection : List.of(List.of("java", "angular"), List.of("java", "javascript"))) {
                assertThatThrownBy(() -> service.create(inlineRequest(type, selection, null), "professor-1"))
                        .isInstanceOfSatisfying(CompositionException.class, failure -> {
                            assertThat(failure.code()).isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
                            assertThat(failure.getMessage()).contains("inline_single_technology_only");
                        });
            }
            assertThatThrownBy(() -> service.create(
                    inlineRequest(type, List.of("javascript"), ExecutionFunction.BACKEND), "professor-1"))
                    .isInstanceOfSatisfying(CompositionException.class, failure -> {
                        assertThat(failure.code()).isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
                        assertThat(failure.getMessage()).contains("execution_function_not_applicable");
                    });
        }
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void aResolvedSelectionFillsAndPersistsEveryField() {
        PracticalChallengeRequest request = request(List.of("javascript"), null, null, null, ExecutionFunction.BACKEND);

        PracticalChallengeResponse response = service.create(request, "professor-1");

        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getCompositionVersion()).isEqualTo(1);
        assertThat(saved.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
        assertThat(response.getFrontendKind()).isEqualTo(FrontendKind.NONE);
        assertThat(response.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
        verify(catalog).resolveType(ALGORITHMS, ProgrammingLanguage.JAVASCRIPT);
    }

    @Test
    void aJavaPlusFrontendSelectionCreatesTheComposedChallengeInAnyClickOrder() {
        for (List<String> clicks : List.of(List.of("java", "angular"), List.of("angular", "java"))) {
            service.create(request(clicks, null, null, null, null), "professor-1");
        }

        verify(catalog, org.mockito.Mockito.times(2)).resolveType(ALGORITHMS, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR);
        org.mockito.ArgumentCaptor<PracticalChallengeEntity> captor =
                org.mockito.ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(saved -> {
            assertThat(saved.getCompositionVersion()).isEqualTo(1);
            assertThat(saved.getExecutionFunction()).isNull();
        });
    }

    @Test
    void fieldsThatDisagreeWithTheSelectionAreRefusedBeforeAnySideEffect() {
        assertRefused(request(List.of("java", "javascript"), ProgrammingLanguage.JAVASCRIPT, null, null, null),
                PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT);
        assertRefused(request(List.of("java", "javascript"), null, FrontendKind.ANGULAR, null, null),
                PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT);
        assertRefused(request(List.of("javascript"), null, FrontendKind.ANGULAR, null, ExecutionFunction.BACKEND),
                PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT);
        assertRefused(request(List.of("javascript"), ProgrammingLanguage.JAVA, null, null, ExecutionFunction.BACKEND),
                PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT);
    }

    @Test
    void aTamperedFunctionOrVersionIsRefused() {
        assertRefused(request(List.of("java"), null, null, null, ExecutionFunction.FRONTEND),
                PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
        assertRefused(request(List.of("java", "javascript"), null, null, null, ExecutionFunction.FRONTEND),
                PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
        assertRefused(request(List.of("java"), null, null, 2, null),
                PracticalErrorCode.COMPOSITION_VERSION_UNSUPPORTED);
    }

    @Test
    void ambiguousUnsupportedAndUnknownSelectionsAreRefused() {
        assertRefused(request(List.of("javascript"), null, null, null, null),
                PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
        assertRefused(request(List.of("javascript", "typescript"), null, null, null, null),
                PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
        assertRefused(request(List.of("csharp", "java"), null, null, null, null),
                PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
        assertRefused(request(List.of("java", "cobol"), null, null, null, null),
                PracticalErrorCode.TECHNOLOGY_UNKNOWN);
    }

    @Test
    void aSelectionThatCreationWouldNotAcceptIsRefusedLikeTheCatalogSaysItIs() {
        PracticalChallengeService partial = serviceOver(new MockEnvironment()
                .withProperty("app.toolchain.javascript.enabled", "true"), false);

        assertThatThrownBy(() -> partial.create(request(List.of("java", "angular"), null, null, null, null),
                "professor-1")).isInstanceOfSatisfying(CompositionException.class, failure -> {
                    assertThat(failure.code()).isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED);
                    assertThat(failure.getMessage()).contains("UNSUPPORTED");
                });
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void aReplayOfAPublishedChallengeMustNameTheSameResolvedComposition() {
        PracticalChallengeEntity published = PracticalChallengeEntity.builder().id(CHALLENGE_ID)
                .userCreatorId("professor-1").challengeType(ChallengeTypeEntity.builder().id("row").build()).compositionVersion(1)
                .executionFunction(ExecutionFunction.BACKEND).build();
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(published));

        assertRefused(request(List.of("javascript"), null, null, null, ExecutionFunction.FRONTEND),
                PracticalErrorCode.COMPOSITION_CONFLICT);
        assertThat(published.getExecutionFunction()).isEqualTo(ExecutionFunction.BACKEND);
    }

    @Test
    void aRequestWithoutTechnologiesKeepsTheDirectFieldsPath() {
        service.create(request(null, ProgrammingLanguage.JAVA, null, null, null), "professor-1");

        PracticalChallengeEntity saved = savedChallenge();
        assertThat(saved.getCompositionVersion()).isNull();
        assertThat(saved.getExecutionFunction()).isNull();
    }

    @Test
    void withoutAResolverASelectionIsRefusedNotIgnored() {
        PracticalChallengeService bare = serviceOver(TechnologySelectionResolverTest.fullDeployment(), false);
        bare.setTechnologySelectionResolver(null);

        assertThatThrownBy(() -> bare.create(request(List.of("java"), null, null, null, null), "professor-1"))
                .isInstanceOfSatisfying(CompositionException.class, failure -> assertThat(failure.code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED));
    }

    private void assertRefused(PracticalChallengeRequest request, PracticalErrorCode code) {
        assertThatThrownBy(() -> service.create(request, "professor-1")).isInstanceOfSatisfying(
                CompositionException.class, failure -> assertThat(failure.code()).isEqualTo(code));
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    private PracticalChallengeEntity savedChallenge() {
        ArgumentCaptor<PracticalChallengeEntity> captor = ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository).save(captor.capture());
        return captor.getValue();
    }

    private static PracticalChallengeRequest request(List<String> technologies, ProgrammingLanguage language,
            FrontendKind frontend, Integer version, ExecutionFunction function) {
        return PracticalChallengeRequest.builder().challengeId(CHALLENGE_ID).title("Add").statement("Sum them.")
                .difficulty(Difficulty.BASIC).type(ALGORITHMS).technologies(technologies).language(language)
                .frontendKind(frontend).compositionVersion(version).executionFunction(function)
                .courseId("course-1").build();
    }

    private static PracticalChallengeRequest inlineRequest(ChallengeType type, List<String> technologies,
            ExecutionFunction function) {
        PracticalChallengeRequest request = request(technologies, null, null, null, function);
        request.setType(type);
        return request;
    }

    // The catalog always stores the profile of the language next to the type: a row without it does not exist.
    private static ChallengeTypeEntity typeOf(ProgrammingLanguage language) {
        return ChallengeTypeEntity.builder().id("row")
                .profile(ProfileEntity.builder().language(LanguageEntity.builder()
                        .id(language.name().toLowerCase(java.util.Locale.ROOT))
                        .name(language.name()).build()).build()).build();
    }
}

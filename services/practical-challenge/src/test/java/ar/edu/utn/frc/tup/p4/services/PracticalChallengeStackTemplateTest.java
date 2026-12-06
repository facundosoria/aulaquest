package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendStackAvailabilityPort;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackAvailabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackContractReader;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.application.WebStackTemplateSources;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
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
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateProvisioningSanitizer.SanitizedTemplate;
import ar.edu.utn.frc.tup.p4.workspace.application.TemplateSnapshotService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningJob;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.PoolBaseContentCopier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A challenge created with a web stack is provisioned from the template pin of that stack, and a challenge
 * created without one keeps the base template it had before the stack existed. The choice belongs to the
 * challenge, so it never reaches the challenge type row every challenge of the same combination shares, and the
 * stack must agree with the rest of the request that names it.
 */
class PracticalChallengeStackTemplateTest {

    private static final String CHALLENGE_ID = "123e4567-e89b-12d3-a456-426614174000";
    private static final String SECOND_CHALLENGE_ID = "223e4567-e89b-12d3-a456-426614174001";
    private static final String COURSE_ID = "course-1";
    private static final String SPRING_STACK = "spring-boot-jpa-h2";
    private static final String SPRING_WITHOUT_PERSISTENCE_STACK = "spring-boot";
    private static final String ASPNET_STACK = "aspnet-core";
    private static final String DOTNET_GRADING_PROFILE = "dotnet10-mstest";
    private static final String ASPNET_TEMPLATE =
            "https://github.com/Plataforma-Unificada-TPI/base-template-dotnet-webapi";
    private static final String ASPNET_SHA = "3b0f5b6c9e70a2c1f3b0e0f1d4c2a9b8e7d6c5f4";
    private static final String CSHARP_ANGULAR_TEMPLATE = "org/base-template-csharp-angular";
    private static final String SPRING_TEMPLATE =
            "https://github.com/Plataforma-Unificada-TPI/base-template-java-springboot-h2";
    private static final String SPRING_SHA = "7e94aac6cf3994e52d2aaf9e1d49ed0bda039b5f";
    private static final String GRADING_PROFILE = "java21-spring";
    private static final String CONSOLE_H2_TEMPLATE = "org/base-template-java-h2-console";
    private static final String CONSOLE_H2_SHA = "1111111111111111111111111111111111111111";
    private static final String GENERATED_URL = "https://git.test/org/challenge-1-template";
    private static final String GENERATED_SHA = "generated-head-sha";
    private static final Instant NOW = Instant.parse("2026-10-31T12:00:00Z");
    private static final String TYPE_ID = "java-algorithms-auto-tests-v1";

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final PracticalChallengeCatalog catalog = mock(PracticalChallengeCatalog.class);
    private final ChallengeTypeEntity sharedType = catalogType();
    private final ChallengeEngineClient engineClient = mock(ChallengeEngineClient.class);
    private final EngineStubDataResolver engineStubResolver = mock(EngineStubDataResolver.class);
    private final MotorAuthoringVerificationPort motorAuthoringVerifier = mock(MotorAuthoringVerificationPort.class);
    private final MotorAuthoringContextPort motorAuthoringContext = mock(MotorAuthoringContextPort.class);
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

    private final PracticalChallengeService service = serviceWith(h2Settings());

    private final GitProviderFactory providerFactory = mock(GitProviderFactory.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final TemplateSnapshotService snapshots = mock(TemplateSnapshotService.class);
    private final TemplateProvisioningSanitizer sanitizer = mock(TemplateProvisioningSanitizer.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);

    private final ChallengeProvisioningJob job = new ChallengeProvisioningJob(repository,
            new ChallengeProvisioningProperties(), organizationGitRepositoryConfigPort, providerFactory,
            baseTemplateResolver, gitProperties, snapshots, workspaceService, sanitizer,
            mock(PoolBaseContentCopier.class), ProvisioningTimings.logOnly(), namingService, new MutableClock(NOW),
            events, mock(TemplateWriteCoordinator.class));

    private final OrganizationGitRepositoryConfig globalConfig = new OrganizationGitRepositoryConfig(
            GitProviderType.GITHUB, "org", java.net.URI.create("https://api.github.com"), 42L);

    @BeforeEach
    void setUp() {
        when(repository.findByIdWithCatalog(anyString())).thenReturn(Optional.empty());
        when(professorIdentityProvider.professorIdentityFor(any(), any()))
                .thenReturn(new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("challenge-1-template");
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .thenReturn(sharedType);
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(globalConfig);
        when(baseTemplateResolver.resolveForPersistence(nullable(String.class), nullable(String.class),
                nullable(String.class), nullable(String.class), eq(ProgrammingLanguage.JAVA),
                eq(FrontendKind.NONE), eq(PersistenceKind.H2)))
                .thenReturn(new ResolvedBaseTemplate(CONSOLE_H2_TEMPLATE, CONSOLE_H2_SHA));
        when(engineStubResolver.resolveOrThrow(anyString())).thenReturn(StubEngineChallengeEntity.builder()
                .id(CHALLENGE_ID).title("Add two numbers").difficulty(Difficulty.BASIC).build());
        when(repository.claimForProvisioning(anyString(), eq(ProvisioningStatus.PROVISIONING), eq(NOW),
                any(), anyString(), anyInt())).thenReturn(1);
        when(repository.renewClaim(anyString(), eq(ProvisioningStatus.PROVISIONING), anyString(), any()))
                .thenReturn(1);
        when(repository.markProvisioned(anyString(), eq(ProvisioningStatus.PROVISIONING),
                eq(ProvisioningStatus.READY), eq(GENERATED_URL), eq(GENERATED_SHA), any(), eq("tests-sha"),
                anyString(), eq(NOW))).thenReturn(1);
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        when(provider.createTemplateRepository(eq(globalConfig), any())).thenReturn(
                new WorkspaceRepository("repo-1", GENERATED_URL, "main", GENERATED_SHA));
        when(sanitizer.sanitize(eq(provider), eq(globalConfig.asCourseConfig()), eq(GENERATED_URL), any()))
                .thenReturn(new SanitizedTemplate(GENERATED_SHA, "tests-sha"));
        when(provider.resolveRef(globalConfig.asCourseConfig(), GENERATED_URL, GENERATED_SHA))
                .thenReturn(new ResolvedGitRef(GENERATED_SHA, "generated-tree"));
        when(snapshots.snapshotForType(any(ChallengeType.class), any(ProgrammingLanguage.class),
                nullable(UUID.class))).thenReturn(new TemplateSnapshot("base", CONSOLE_H2_TEMPLATE,
                "generated-tree", List.of(new WorkspaceFile("README.md", "# Base"))));
    }

    @Test
    void aChallengeCreatedWithTheSpringStackProvisionsTheSpringTemplateInsteadOfTheConsoleOne() {
        StackBaseTemplates stackTemplates = stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA)));
        service.setStackBaseTemplates(stackTemplates);
        job.setStackBaseTemplates(stackTemplates);

        service.create(springRequest(CHALLENGE_ID, SPRING_STACK), "professor-1");

        PracticalChallengeEntity created = savedChallenge(CHALLENGE_ID);
        assertThat(created.getStackId()).isEqualTo(SPRING_STACK);
        assertThat(sharedType.getTemplateRepositoryUrl()).isNull();
        assertThat(sharedType.getTemplateVersionCommitSha()).isNull();
        verify(baseTemplateResolver, never()).resolveForPersistence(any(), any(), any(), any(), any(), any(), any());
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(created));

        job.run(CHALLENGE_ID);

        CreateTemplateCommand command = createdCommand();
        assertThat(command.baseTemplateRepository()).isEqualTo(SPRING_TEMPLATE);
        assertThat(command.baseTemplateRepository()).isNotEqualTo(CONSOLE_H2_TEMPLATE);
        verify(baseTemplateResolver, never()).resolveForPersistence(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aRefactoringChallengeAcceptsTheSpringBootStackWithoutPersistence() {
        StackBaseTemplates stacks = stackTemplates(Map.of(SPRING_WITHOUT_PERSISTENCE_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA)));
        service.setStackBaseTemplates(stacks);
        when(catalog.resolveType(ChallengeType.REFACTORING, ProgrammingLanguage.JAVA)).thenReturn(sharedType);
        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, SPRING_WITHOUT_PERSISTENCE_STACK);
        request.setType(ChallengeType.REFACTORING);
        request.setPersistenceKind(null);

        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse response =
                service.create(request, "professor-1");

        assertThat(response.getStackId()).isEqualTo(SPRING_WITHOUT_PERSISTENCE_STACK);
        assertThat(savedChallenge(CHALLENGE_ID).getStackId()).isEqualTo(SPRING_WITHOUT_PERSISTENCE_STACK);
    }

    @Test
    void aRefactoringChallengeRefusesTheSpringStackWithInMemoryH2() {
        service.setStackBaseTemplates(springStack());
        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, SPRING_STACK);
        request.setType(ChallengeType.REFACTORING);

        assertThatThrownBy(() -> service.create(request, "professor-1"))
                .isInstanceOf(CompositionException.class)
                .hasMessageContaining("not available for REFACTORING")
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.STACK_UNAVAILABLE));
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void anotherChallengeTypeStillAcceptsTheSpringStackWithH2() {
        service.setStackBaseTemplates(springStack());

        service.create(springRequest(CHALLENGE_ID, SPRING_STACK), "professor-1");

        assertThat(savedChallenge(CHALLENGE_ID).getStackId()).isEqualTo(SPRING_STACK);
    }

    @Test
    void aSecondChallengeOfTheSameTypeRowDoesNotInheritTheStackOfTheFirst() {
        StackBaseTemplates stackTemplates = stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA)));
        service.setStackBaseTemplates(stackTemplates);
        job.setStackBaseTemplates(stackTemplates);

        service.create(springRequest(CHALLENGE_ID, SPRING_STACK), "professor-1");
        service.create(springRequest(SECOND_CHALLENGE_ID, null), "professor-1");

        PracticalChallengeEntity second = savedChallenge(SECOND_CHALLENGE_ID);
        assertThat(second.getStackId()).isNull();
        when(repository.findByIdWithCatalog(SECOND_CHALLENGE_ID)).thenReturn(Optional.of(second));

        job.run(SECOND_CHALLENGE_ID);

        assertThat(createdCommand().baseTemplateRepository()).isEqualTo(CONSOLE_H2_TEMPLATE);
        assertThat(sharedType.getTemplateRepositoryUrl()).isNull();
    }

    @Test
    void aStackThisDeploymentCannotRunIsRefusedWithTheReasonItAlreadyComputes() {
        service.setStackBaseTemplates(stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(false, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA))));

        assertThatThrownBy(() -> service.create(springRequest(CHALLENGE_ID, SPRING_STACK), "professor-1"))
                .isInstanceOf(CompositionException.class)
                .hasMessageStartingWith(WebStackAvailabilityService.NOT_ENABLED)
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.STACK_UNAVAILABLE));
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void aStackThatIsNotInTheBundledContractIsAValidationError() {
        service.setStackBaseTemplates(stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA))));

        assertThatThrownBy(() -> service.create(springRequest(CHALLENGE_ID, "spring-boot-mongo"), "professor-1"))
                .isInstanceOf(CompositionException.class)
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.STACK_ID_UNKNOWN));
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void aRequestWithoutAStackKeepsProvisioningFromTheConsoleTemplate() {
        StackBaseTemplates stackTemplates = stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA)));
        service.setStackBaseTemplates(stackTemplates);
        job.setStackBaseTemplates(stackTemplates);

        service.create(springRequest(CHALLENGE_ID, null), "professor-1");

        PracticalChallengeEntity created = savedChallenge(CHALLENGE_ID);
        assertThat(created.getStackId()).isNull();
        assertThat(sharedType.getTemplateRepositoryUrl()).isNull();
        verify(baseTemplateResolver).resolveForPersistence(nullable(String.class), nullable(String.class),
                nullable(String.class), nullable(String.class), eq(ProgrammingLanguage.JAVA),
                eq(FrontendKind.NONE), eq(PersistenceKind.H2));
        when(repository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(created));

        job.run(CHALLENGE_ID);

        assertThat(createdCommand().baseTemplateRepository()).isEqualTo(CONSOLE_H2_TEMPLATE);
    }

    @Test
    void aStackThatContradictsTheLanguageOfTheRequestIsRefused() {
        service.setStackBaseTemplates(springStack());

        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, SPRING_STACK);
        request.setLanguage(ProgrammingLanguage.CSHARP);

        assertThatThrownBy(() -> service.create(request, "professor-1"))
                .isInstanceOf(CompositionException.class)
                .hasMessageContaining("language CSHARP disagrees with the stack " + SPRING_STACK)
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT));
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    @Test
    void aStackNextToAFrontendOfTheRequestIsAccepted() {
        service.setStackBaseTemplates(springStack());
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR)).thenReturn(sharedType);

        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, SPRING_STACK);
        request.setFrontendKind(FrontendKind.ANGULAR);
        request.setPersistenceKind(null);

        service.create(request, "professor-1");

        PracticalChallengeEntity created = savedChallenge(CHALLENGE_ID);
        assertThat(created.getStackId()).isEqualTo(SPRING_STACK);
        assertThat(created.getPersistenceKind()).isNull();
        verify(baseTemplateResolver).resolveSelectedFrontend(nullable(String.class), nullable(String.class),
                nullable(String.class), nullable(String.class), eq(ProgrammingLanguage.JAVA),
                eq(FrontendKind.ANGULAR));
        verify(baseTemplateResolver, never()).resolveForPersistence(any(), any(), any(), any(), any(), any(), any());
        verify(baseTemplateResolver, never()).resolve(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aStackCarriesThePersistenceSoTheLegacyH2PinIsNotRequired() {
        service.setStackBaseTemplates(springStack());
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA,
                FrontendKind.ANGULAR)).thenReturn(sharedType);

        // springRequest sends persistence_kind H2; a stack pinned to jpa_h2 already carries it, so the legacy
        // Java plus H2 pin, which no deployment has to configure for a stack challenge, must not refuse it.
        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, SPRING_STACK);
        request.setFrontendKind(FrontendKind.ANGULAR);

        service.create(request, "professor-1");

        PracticalChallengeEntity created = savedChallenge(CHALLENGE_ID);
        assertThat(created.getStackId()).isEqualTo(SPRING_STACK);
        assertThat(created.getPersistenceKind()).isEqualTo(PersistenceKind.H2);
        verify(baseTemplateResolver, never()).resolveForPersistence(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aCsharpStackNextToAFrontendIsAcceptedAndResolvesItsOwnFrontendPin() {
        StackBaseTemplates stacks = stackTemplates(Map.of(ASPNET_STACK,
                new WebStackSettings(true, DOTNET_GRADING_PROFILE, ASPNET_TEMPLATE, ASPNET_SHA)));
        PracticalChallengeService csharpService = serviceWith(csharpFrontendSettings());
        csharpService.setStackBaseTemplates(stacks);
        when(catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.CSHARP,
                FrontendKind.ANGULAR)).thenReturn(sharedType);

        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, ASPNET_STACK);
        request.setLanguage(ProgrammingLanguage.CSHARP);
        request.setFrontendKind(FrontendKind.ANGULAR);
        request.setPersistenceKind(null);

        csharpService.create(request, "professor-1");

        assertThat(savedChallenge(CHALLENGE_ID).getStackId()).isEqualTo(ASPNET_STACK);
        verify(catalog).resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.CSHARP,
                FrontendKind.ANGULAR);
        verify(baseTemplateResolver).resolveSelectedFrontend(nullable(String.class), nullable(String.class),
                nullable(String.class), nullable(String.class), eq(ProgrammingLanguage.CSHARP),
                eq(FrontendKind.ANGULAR));
    }

    @Test
    void aStackThatDoesNotKeepThePersistenceOfTheRequestIsRefused() {
        service.setStackBaseTemplates(stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA),
                SPRING_WITHOUT_PERSISTENCE_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA))));

        assertThatThrownBy(() -> service.create(
                springRequest(CHALLENGE_ID, SPRING_WITHOUT_PERSISTENCE_STACK), "professor-1"))
                .isInstanceOf(CompositionException.class)
                .hasMessageContaining("persistence_kind H2 disagrees with the stack "
                        + SPRING_WITHOUT_PERSISTENCE_STACK)
                .satisfies(failure -> assertThat(((CompositionException) failure).code())
                        .isEqualTo(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT));
        verify(repository, never()).save(any());
        verifyNoInteractions(engineClient, dispatcher);
    }

    private PracticalChallengeEntity savedChallenge(String challengeId) {
        var captor = org.mockito.ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository, atLeastOnce()).save(captor.capture());
        return captor.getAllValues().stream().filter(row -> challengeId.equals(row.getId())).findFirst()
                .orElseThrow();
    }

    private CreateTemplateCommand createdCommand() {
        var captor = org.mockito.ArgumentCaptor.forClass(CreateTemplateCommand.class);
        verify(provider).createTemplateRepository(eq(globalConfig), captor.capture());
        return captor.getValue();
    }

    private static ChallengeTypeEntity catalogType() {
        return ChallengeTypeEntity.builder()
                .id(TYPE_ID)
                .profile(ProfileEntity.builder()
                        .language(LanguageEntity.builder().id("java").name("JAVA").build())
                        .build())
                .build();
    }

    private static ToolchainProperties h2Settings() {
        return ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.java.h2.base-template-repository", CONSOLE_H2_TEMPLATE)
                .withProperty("app.toolchain.java.h2.base-template-commit-sha", CONSOLE_H2_SHA));
    }

    private static ToolchainProperties csharpFrontendSettings() {
        return ToolchainProperties.from(new MockEnvironment()
                .withProperty("app.toolchain.java.h2.base-template-repository", CONSOLE_H2_TEMPLATE)
                .withProperty("app.toolchain.java.h2.base-template-commit-sha", CONSOLE_H2_SHA)
                .withProperty("app.toolchain.csharp.frontend.angular.base-template-repository",
                        CSHARP_ANGULAR_TEMPLATE));
    }

    private PracticalChallengeService serviceWith(ToolchainProperties settings) {
        return new PracticalChallengeService(repository, catalog, engineClient, engineStubResolver,
                motorAuthoringVerifier, motorAuthoringContext, organizationGitRepositoryConfigPort,
                baseTemplateResolver, gitProperties, workspaceService, namingService, professorIdentityProvider,
                languagePolicy(),
                new ChallengeCompositionAvailability((FrontendStackAvailabilityPort) null, settings, null, null),
                dispatcher, provisioningService, accessPolicy,
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(PoolVariantEvaluationConfigCopier.class));
    }

    /**
     * Policy of a deployment that also runs C#, so a request that names a Java stack in C# reaches the stack
     * agreement instead of being refused by the toolchain of the language first.
     * @return the language policy of the test
     */
    private static ChallengeLanguagePolicy languagePolicy() {
        return new ChallengeLanguagePolicy(new ToolchainRegistry(
                List.of(new JavaToolchainModule(), new CSharpToolchainModule()),
                ToolchainProperties.from(new MockEnvironment()
                        .withProperty("app.toolchain.csharp.enabled", "true")
                        .withProperty("app.toolchain.csharp.sandbox-profile-id", "dotnet10-mstest"))));
    }

    /** Stable codes the resolver answers when the persistence or the stack is what stops the selection. */
    private static final Set<String> PERSISTENCE_OR_STACK_REASONS =
            Set.of("persistence_unavailable", "stack_mismatch", "h2_requires_java");

    /** Codes creation answers (422) when the persistence or the stack is what stops the request. */
    private static final Set<String> PERSISTENCE_OR_STACK_CODES = Set.of(
            PracticalErrorCode.PERSISTENCE_KIND_UNAVAILABLE.name(),
            PracticalErrorCode.PERSISTENCE_KIND_NOT_APPLICABLE.name(),
            PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT.name());

    static Stream<Arguments> everySelectionAndStack() {
        List<Arguments> rows = new ArrayList<>();
        for (String backend : List.of("java", "csharp")) {
            for (String frontend : List.of("none", "angular", "typescript", "javascript")) {
                for (String persistence : List.of("none", "h2")) {
                    for (String stack : Arrays.asList(null, SPRING_WITHOUT_PERSISTENCE_STACK, SPRING_STACK,
                            ASPNET_STACK, "aspnet-core-efcore-sqlite")) {
                        rows.add(Arguments.of(backend, frontend, persistence, stack));
                    }
                }
            }
        }
        return rows.stream();
    }

    /**
     * The catalog and creation share one persistence and stack rule: the resolver answers RESOLVED exactly when
     * creation, sent the same language, frontend, persistence and stack as explicit fields (so the resolver is not
     * consulted on that side), does not refuse it, and every refusal on one side is a persistence or stack refusal
     * on the other. Both sides read the same deployment, which pins a verified Java + H2 template.
     */
    @ParameterizedTest(name = "{0} + {1} + {2} with stack {3}")
    @MethodSource("everySelectionAndStack")
    void theCatalogResolvesExactlyWhatCreationAcceptsForPersistenceAndStack(String backend, String frontend,
            String persistence, String stackId) {
        TechnologySelectionResolver resolver = TechnologySelectionResolverTest.resolverOver(
                TechnologySelectionResolverCombinationMatrixTest.h2Deployment(), true);
        resolver.setStackBaseTemplates(allStacks());
        TechnologySelectionResponse answer = resolver.resolve(new TechnologySelectionRequest(
                TechnologySelectionResolverCombinationMatrixTest.selection(backend, frontend, persistence), null,
                null, null, stackId));

        PracticalChallengeService creation = serviceWith(
                ToolchainProperties.from(TechnologySelectionResolverCombinationMatrixTest.h2Deployment()));
        creation.setStackBaseTemplates(allStacks());
        when(catalog.resolveType(any(ChallengeType.class), any(ProgrammingLanguage.class))).thenReturn(sharedType);
        when(catalog.resolveType(any(ChallengeType.class), any(ProgrammingLanguage.class), any(FrontendKind.class)))
                .thenReturn(sharedType);
        PracticalChallengeRequest request = springRequest(CHALLENGE_ID, stackId);
        request.setLanguage("java".equals(backend) ? ProgrammingLanguage.JAVA : ProgrammingLanguage.CSHARP);
        request.setFrontendKind("none".equals(frontend) ? FrontendKind.NONE
                : FrontendKind.valueOf(frontend.toUpperCase(java.util.Locale.ROOT)));
        request.setPersistenceKind("h2".equals(persistence) ? PersistenceKind.H2 : null);
        String refusal = refusalOf(() -> creation.create(request, "professor-1"));

        if (TechnologySelectionResolver.RESOLVED.equals(answer.status())) {
            assertThat(refusal).as("creation of a selection the catalog resolves").isNull();
        } else {
            assertThat(answer.unsupportedReason()).isIn(PERSISTENCE_OR_STACK_REASONS);
            assertThat(refusal).as("creation of a selection the catalog refuses").isIn(PERSISTENCE_OR_STACK_CODES);
        }
    }

    private static String refusalOf(Runnable creation) {
        try {
            creation.run();
            return null;
        } catch (CompositionException refused) {
            return refused.code().name();
        } catch (RuntimeException other) {
            return other.getClass().getSimpleName() + ": " + other.getMessage();
        }
    }

    /**
     * Every web stack of the bundled contract a creation request can name, enabled and pinned.
     * @return the stack resolver
     */
    static StackBaseTemplates allStacks() {
        return stackTemplates(Map.of(
                SPRING_STACK, new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA),
                SPRING_WITHOUT_PERSISTENCE_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA),
                ASPNET_STACK, new WebStackSettings(true, DOTNET_GRADING_PROFILE, ASPNET_TEMPLATE, ASPNET_SHA),
                "aspnet-core-efcore-sqlite",
                new WebStackSettings(true, DOTNET_GRADING_PROFILE, ASPNET_TEMPLATE, ASPNET_SHA)));
    }

    private static StackBaseTemplates springStack() {
        return stackTemplates(Map.of(SPRING_STACK,
                new WebStackSettings(true, GRADING_PROFILE, SPRING_TEMPLATE, SPRING_SHA)));
    }

    private static StackBaseTemplates stackTemplates(Map<String, WebStackSettings> settings) {
        WebStackTemplateSources templates = new WebStackTemplateSources(settings::get,
                (repository, commitSha, organizationId) -> List.of());
        return new StackBaseTemplates(new WebStackAvailabilityService(() -> contract(), definition -> Optional.empty(),
                templates, settings::get), templates, settings::get);
    }

    private static WebStackContract contract() {
        try (InputStream in = PracticalChallengeStackTemplateTest.class
                .getResourceAsStream("/fullstack/web-stacks-v1.json")) {
            if (in == null) {
                throw new IllegalStateException("The bundled stack contract is missing");
            }
            return WebStackContractReader.parse(in.readAllBytes());
        } catch (IOException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static PracticalChallengeRequest springRequest(String challengeId, String stackId) {
        return PracticalChallengeRequest.builder()
                .challengeId(challengeId)
                .title("Add two numbers")
                .statement("Read two numbers and print their sum.")
                .difficulty(Difficulty.BASIC)
                .type(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS)
                .language(ProgrammingLanguage.JAVA)
                .frontendKind(FrontendKind.NONE)
                .courseId(COURSE_ID)
                .compositionVersion(1)
                .persistenceKind(PersistenceKind.H2)
                .stackId(stackId)
                .build();
    }
}

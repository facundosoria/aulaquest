package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.config.CohortOwnershipPort;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextRejectedException;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;
import ar.edu.utn.frc.tup.p4.services.PoolVariantEvaluationConfigCopier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.setField;

/**
 * VPCR provisioning: the row must be READY at once, without resolving the
 * professor Git identity, or reserving a repository, and without queuing the
 * provisioning job. Organization ownership and cohort access still apply.
 */
class VpcrProvisioningTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private PracticalChallengeJpaRepository repository;
    private PracticalChallengeCatalog catalog;
    private ChallengeEngineClient engineClient;
    private EngineStubDataResolver engineStubResolver;
    private MotorAuthoringVerificationPort motorAuthoringVerifier;
    private MotorAuthoringContextPort motorAuthoringContext;
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;
    private BaseTemplateResolver baseTemplateResolver;
    private WorkspaceGitProperties gitProperties;
    private WorkspaceService workspaceService;
    private RepositoryNamingService namingService;
    private ProfessorIdentityProvider professorIdentityProvider;
    private ChallengeLanguagePolicy languagePolicy;
    private ChallengeCompositionAvailability composition;
    private ChallengeAccessPolicy accessPolicy;
    private ChallengeProvisioningDispatcher provisioningDispatcher;
    private ChallengeProvisioningService provisioningService;
    private OrganizationAccess organizationAccess;
    private CohortOwnershipPort cohortOwnership;

    private PracticalChallengeService service;

    @BeforeEach
    void setUp() {
        repository = mock(PracticalChallengeJpaRepository.class);
        catalog = mock(PracticalChallengeCatalog.class);
        engineClient = mock(ChallengeEngineClient.class);
        engineStubResolver = mock(EngineStubDataResolver.class);
        motorAuthoringVerifier = mock(MotorAuthoringVerificationPort.class);
        motorAuthoringContext = mock(MotorAuthoringContextPort.class);
        organizationGitRepositoryConfigPort = mock(OrganizationGitRepositoryConfigPort.class);
        baseTemplateResolver = mock(BaseTemplateResolver.class);
        gitProperties = mock(WorkspaceGitProperties.class);
        workspaceService = mock(WorkspaceService.class);
        namingService = mock(RepositoryNamingService.class);
        professorIdentityProvider = mock(ProfessorIdentityProvider.class);
        languagePolicy = mock(ChallengeLanguagePolicy.class);
        composition = mock(ChallengeCompositionAvailability.class);
        accessPolicy = mock(ChallengeAccessPolicy.class);
        provisioningDispatcher = mock(ChallengeProvisioningDispatcher.class);
        provisioningService = mock(ChallengeProvisioningService.class);
        organizationAccess = mock(OrganizationAccess.class);
        cohortOwnership = mock(CohortOwnershipPort.class);

        service = new PracticalChallengeService(
                repository, catalog, engineClient, engineStubResolver, motorAuthoringVerifier,
                motorAuthoringContext, organizationGitRepositoryConfigPort, baseTemplateResolver,
                gitProperties, workspaceService, namingService, professorIdentityProvider,
                languagePolicy, composition, provisioningDispatcher, provisioningService,
                accessPolicy, new TransactionTemplate(), mock(PoolVariantEvaluationConfigCopier.class));
        setField(service, "organizationAccess", organizationAccess);
        service.setCohortOwnership(cohortOwnership);

        when(repository.findByIdWithCatalog(anyString())).thenReturn(Optional.empty());
        when(organizationAccess.organizationForNewChallenge()).thenReturn(ORGANIZATION_ID);

        ChallengeTypeEntity javaType = challengeType(ProgrammingLanguage.JAVA);
        when(catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, ProgrammingLanguage.JAVA))
                .thenReturn(javaType);
        when(composition.composabilityProblem(ProgrammingLanguage.JAVA, FrontendKind.NONE))
                .thenReturn(java.util.Optional.empty());

        StubEngineChallengeEntity engineData = StubEngineChallengeEntity.builder()
                .id("challenge-vpcr-1").title("Review").difficulty(Difficulty.BASIC).build();
        when(engineStubResolver.resolveOrThrow("challenge-vpcr-1")).thenReturn(engineData);

        when(repository.save(any(PracticalChallengeEntity.class))).thenAnswer(invocation ->
                invocation.getArgument(0));
    }

    @ParameterizedTest
    @EnumSource(ProgrammingLanguage.class)
    void createsVpcrReadyInEveryLanguageWithoutGitIdentityOrProvisioningJob(ProgrammingLanguage language) {
        ChallengeTypeEntity challengeType = challengeType(language);
        when(catalog.resolveType(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, language)).thenReturn(challengeType);
        when(composition.composabilityProblem(language, FrontendKind.NONE))
                .thenReturn(java.util.Optional.empty());
        PracticalChallengeRequest request = vpcrRequest(language);
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        when(accessPolicy.canEditCohort("cohort-1", "teacher-1")).thenReturn(true);

        PracticalChallengeResponse created = service.create(request, "teacher-1");

        assertEquals(ProvisioningStatus.READY, created.getProvisioningStatus());
        assertEquals("", created.getRepositoryUrl());

        var saved = captureSavedChallenge();
        assertEquals(ProvisioningStatus.READY, saved.getProvisioningStatus());
        assertNull(saved.getRepositorySlug());
        assertEquals("", saved.getRepositoryUrl());
        assertEquals(ORGANIZATION_ID, saved.getOrganizationId());

        verify(organizationGitRepositoryConfigPort, never()).resolve(any());
        verify(organizationAccess, times(2)).organizationForNewChallenge();
        verify(professorIdentityProvider, never()).professorIdentityFor(anyString(), any());
        verify(namingService, never()).reserveTemplateName(anyString(), anyString(), anyString());
        verify(provisioningDispatcher, never()).submitAfterCommit(anyString());
        verify(cohortOwnership).requireOwnedBy("cohort-1", ORGANIZATION_ID);
        verifyNoInteractions(baseTemplateResolver);
        verifyNoInteractions(motorAuthoringVerifier);
        if (language == ProgrammingLanguage.CSHARP) {
            verify(composition, never()).templateProblem(any(), any(), any());
        }
    }

    @Test
    void vpcrCreationStillRejectsCreatorsWithoutCohortEditAccess() {
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        when(accessPolicy.canEditCohort("cohort-1", "teacher-1")).thenReturn(false);
        when(accessPolicy.canViewCohort("cohort-1", "teacher-1")).thenReturn(true);

        assertThrows(MotorAuthoringContextRejectedException.class,
                () -> service.create(vpcrRequest(ProgrammingLanguage.JAVA), "teacher-1"));

        verify(cohortOwnership).requireOwnedBy("cohort-1", ORGANIZATION_ID);
        verify(repository, never()).save(any(PracticalChallengeEntity.class));
    }

    private static PracticalChallengeRequest vpcrRequest(ProgrammingLanguage language) {
        PracticalChallengeRequest request = new PracticalChallengeRequest(
                "challenge-vpcr-1", "Review the pull request", "Find the issue",
                Difficulty.BASIC, ChallengeType.VIRTUAL_PEER_CODE_REVIEW, language, "course-1");
        request.setCourseCohortId("cohort-1");
        return request;
    }

    private ChallengeTypeEntity challengeType(ProgrammingLanguage language) {
        ChallengeTypeEntity challengeType = mock(ChallengeTypeEntity.class);
        ProfileEntity profile = mock(ProfileEntity.class);
        LanguageEntity languageEntity = mock(LanguageEntity.class);
        when(languageEntity.getName()).thenReturn(language.name());
        when(profile.getLanguage()).thenReturn(languageEntity);
        when(challengeType.getProfile()).thenReturn(profile);
        when(challengeType.getFrontendKind()).thenReturn(FrontendKind.NONE);
        when(catalog.typeOf(challengeType)).thenReturn(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        return challengeType;
    }

    private PracticalChallengeEntity captureSavedChallenge() {
        var captured = org.mockito.ArgumentCaptor.forClass(PracticalChallengeEntity.class);
        verify(repository).save(captured.capture());
        return captured.getValue();
    }
}

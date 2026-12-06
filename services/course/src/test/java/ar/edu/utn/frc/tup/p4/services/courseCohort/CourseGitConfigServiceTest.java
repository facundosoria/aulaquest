package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationAdapter;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerifier;
import ar.edu.utn.frc.tup.p4.configs.GitProviderProperties;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitConfigResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortGitInstallationStartResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import ar.edu.utn.frc.tup.p4.mappers.CourseGitConfigMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseIntegrationRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.Completion;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.PendingFlow;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.StartResult;
import ar.edu.utn.frc.tup.p4.services.courseCohort.GitInstallationFlowException.Reason;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CourseGitConfigServiceTest {

    private static final UUID COHORT_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String ORG_NAME = "tpi-cohort-2026-1";

    @Mock
    private CourseCohortRepository courseCohortRepository;

    @Mock
    private CourseIntegrationRepository courseIntegrationRepository;

    @Mock
    private CohortGitInstallationFlowService installationFlowService;

    @Mock
    private GitHubAppInstallationAdapter installationAdapter;

    @Mock
    private CohortMembershipResolver membershipResolver;

    @Mock
    private GitHubAppInstallationVerifier installationVerifier;

    private PlatformTransactionManager transactionManager;
    private GitProviderProperties gitProviderProperties;
    private CourseGitConfigMapper courseGitConfigMapper;
    private CourseGitConfigService service;

    @BeforeEach
    void setUp() {
        lenient().when(courseCohortRepository.findUnscopedOrganizationIdByIdAndActiveTrue(any()))
                .thenReturn(Optional.of(TestOrganization.ID));
        gitProviderProperties = new GitProviderProperties();
        courseGitConfigMapper = new CourseGitConfigMapper();
        transactionManager = mock(PlatformTransactionManager.class);
        service = new CourseGitConfigService(
                courseCohortRepository,
                courseIntegrationRepository,
                gitProviderProperties,
                courseGitConfigMapper,
                installationFlowService,
                installationAdapter,
                membershipResolver,
                installationVerifier,
                transactionManager
        );
    }

    @Test
    void getGitConfig_returnsConfiguredAndEnabledWhenIntegrationExists() {
        CourseCohort cohort = CourseCohort.builder()
                .id(COHORT_ID)
                .active(true)
                .startDate(LocalDate.of(2026, 4, 1))
                .endDate(LocalDate.of(2026, 7, 31))
                .build();
        CourseIntegration integration = CourseIntegration.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName(ORG_NAME)
                .installationId("inst_123")
                .credentialRef("cred_ref_456")
                .active(true)
                .build();

        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(integration));

        CourseCohortGitConfigResponseDto result = service.getGitConfig(COHORT_ID);

        assertThat(result).isNotNull();
        assertThat(result.getProvider()).isEqualTo("GITHUB");
        assertThat(result.getOrganization()).isEqualTo(ORG_NAME);
        assertThat(result.getConfigured()).isTrue();
        assertThat(result.getEnabled()).isTrue();
        assertThat(result.getApiBaseUrl()).isEqualTo("https://api.github.com");
    }

    @Test
    void getGitConfig_returnsNotEnabledWhenCohortIsArchived() {
        CourseCohort cohort = CourseCohort.builder()
                .id(COHORT_ID)
                .active(true)
                .status(CohortStatus.ARCHIVED)
                .build();
        CourseIntegration integration = CourseIntegration.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName(ORG_NAME)
                .active(true)
                .build();

        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(integration));

        CourseCohortGitConfigResponseDto result = service.getGitConfig(COHORT_ID);

        assertThat(result.getConfigured()).isTrue();
        assertThat(result.getEnabled()).isFalse();
    }

    @Test
    void getGitConfig_usesCustomApiBaseUrlWhenConfigured() {
        gitProviderProperties.setProviders(Map.of(
                "github", new GitProviderProperties.ProviderConfig("https://github.custom-enterprise.internal/api/v3")
        ));

        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();
        CourseIntegration integration = CourseIntegration.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName(ORG_NAME)
                .active(true)
                .build();

        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(integration));

        CourseCohortGitConfigResponseDto result = service.getGitConfig(COHORT_ID);

        assertThat(result.getApiBaseUrl()).isEqualTo("https://github.custom-enterprise.internal/api/v3");
    }

    @Test
    void getGitConfig_throwsNotFoundWhenCohortDoesNotExist() {
        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getGitConfig(COHORT_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
                    assertThat(rse.getReason()).isEqualTo(CourseGitConfigService.COHORT_NOT_FOUND_MSG);
                });
    }

    @Test
    void getGitConfig_throwsConflictWhenCohortExistsButNoIntegrationConfigured() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();
        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getGitConfig(COHORT_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(rse.getReason()).isEqualTo(CourseGitConfigService.GIT_NOT_CONFIGURED_MSG);
                });
    }

    @Test
    void getGitConfig_throwsConflictWhenIntegrationOrganizationIsBlank() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();
        CourseIntegration integration = CourseIntegration.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName("   ")
                .active(true)
                .build();

        when(courseCohortRepository.findByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(integration));

        assertThatThrownBy(() -> service.getGitConfig(COHORT_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(rse.getReason()).isEqualTo(CourseGitConfigService.GIT_NOT_CONFIGURED_MSG);
                });
    }

    @Test
    void setGitIntegrationOnCreation_savesNewActiveIntegrationWhenOrgProvided() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();

        service.setGitIntegrationOnCreation(cohort, "  my-org  ", USER_ID);

        ArgumentCaptor<CourseIntegration> captor = ArgumentCaptor.forClass(CourseIntegration.class);
        verify(courseIntegrationRepository).save(captor.capture());

        CourseIntegration saved = captor.getValue();
        assertThat(saved.getCourseCohort()).isEqualTo(cohort);
        assertThat(saved.getProviderType()).isEqualTo("GITHUB");
        assertThat(saved.getOrganizationName()).isEqualTo("my-org");
        assertThat(saved.getCreatedUser()).isEqualTo(USER_ID);
        assertThat(saved.getLastUpdatedUser()).isEqualTo(USER_ID);
        assertThat(saved.isActive()).isTrue();
    }

    @Test
    void setGitIntegrationOnCreation_doesNothingWhenOrgNullOrBlank() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();

        service.setGitIntegrationOnCreation(cohort, null, USER_ID);
        service.setGitIntegrationOnCreation(cohort, "   ", USER_ID);

        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void configureGitIntegration_createsWhenNoneExists() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.empty());

        service.configureGitIntegration(cohort, "new-org", USER_ID);

        ArgumentCaptor<CourseIntegration> captor = ArgumentCaptor.forClass(CourseIntegration.class);
        verify(courseIntegrationRepository).save(captor.capture());
        assertThat(captor.getValue().getOrganizationName()).isEqualTo("new-org");
        assertThat(captor.getValue().isActive()).isTrue();
    }

    @Test
    void configureGitIntegration_updatesExistingIntegration() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();
        CourseIntegration existing = CourseIntegration.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName("old-org")
                .active(true)
                .build();

        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(existing));

        service.configureGitIntegration(cohort, "updated-org", USER_ID);

        verify(courseIntegrationRepository).save(existing);
        assertThat(existing.getOrganizationName()).isEqualTo("updated-org");
        assertThat(existing.getLastUpdatedUser()).isEqualTo(USER_ID);
        assertThat(existing.isActive()).isTrue();
    }

    @Test
    void configureGitIntegration_clearsExistingWhenBlank() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();
        CourseIntegration existing = CourseIntegration.builder()
                .id(UUID.randomUUID())
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName("old-org")
                .active(true)
                .build();

        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(existing));

        service.configureGitIntegration(cohort, "", USER_ID);

        verify(courseIntegrationRepository).save(existing);
        assertThat(existing.isActive()).isFalse();
        assertThat(existing.getLastUpdatedUser()).isEqualTo(USER_ID);
    }

    @Test
    void configureGitIntegration_doesNothingWhenNull() {
        CourseCohort cohort = CourseCohort.builder().id(COHORT_ID).active(true).build();

        service.configureGitIntegration(cohort, null, USER_ID);

        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void startInstallation_startsWithoutAnyConfiguredIntegration() {
        UUID flowId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(600);
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(membership(CohortStatus.ACTIVE, true));
        when(installationFlowService.start(COHORT_ID, USER_ID))
                .thenReturn(new StartResult(flowId, "raw-state", expiresAt));
        when(installationAdapter.buildInstallationUrl("raw-state"))
                .thenReturn("https://github.com/apps/tpi-course/installations/new?state=raw-state");

        CourseCohortGitInstallationStartResponseDto result = service.startInstallation(COHORT_ID, USER_ID);

        assertThat(result.getFlowId()).isEqualTo(flowId);
        assertThat(result.getRedirectUrl())
                .isEqualTo("https://github.com/apps/tpi-course/installations/new?state=raw-state");
        assertThat(result.getExpiresAt().toInstant()).isEqualTo(expiresAt);
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void startInstallation_rejectsMembershipWithoutWriteAccess() {
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(membership(CohortStatus.ACTIVE, false));

        assertThatThrownBy(() -> service.startInstallation(COHORT_ID, USER_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.FORBIDDEN));

        verify(installationFlowService, never()).start(any(), any());
    }

    @Test
    void startInstallation_rejectsArchivedCohort() {
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(membership(CohortStatus.ARCHIVED, true));

        assertThatThrownBy(() -> service.startInstallation(COHORT_ID, USER_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(installationFlowService, never()).start(any(), any());
    }

    @Test
    void startInstallation_mapsAnExistingPendingFlowToConflict() {
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(membership(CohortStatus.ACTIVE, true));
        when(installationFlowService.start(COHORT_ID, USER_ID))
                .thenThrow(new GitInstallationFlowException(Reason.PENDING_FLOW_EXISTS,
                        "An installation flow is already pending for this cohort"));

        assertThatThrownBy(() -> service.startInstallation(COHORT_ID, USER_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.CONFLICT));

        verify(installationAdapter, never()).buildInstallationUrl(any());
    }

    @Test
    void startInstallation_mapsMissingGitHubAppConfiguration() {
        when(membershipResolver.getMembership(COHORT_ID))
                .thenReturn(membership(CohortStatus.ACTIVE, true));
        when(installationFlowService.start(COHORT_ID, USER_ID))
                .thenReturn(new StartResult(UUID.randomUUID(), "raw-state", Instant.now().plusSeconds(600)));
        when(installationAdapter.buildInstallationUrl("raw-state"))
                .thenThrow(new GitHubAppInstallationException(
                        GitHubAppInstallationException.Reason.NOT_CONFIGURED));

        assertThatThrownBy(() -> service.startInstallation(COHORT_ID, USER_ID))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void completeInstallation_createsActiveIntegrationFromNoConfigurationAfterVerification() {
        CourseCohort cohort = activeCohort();
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, "Canonical-Org", "Organization"));
        when(installationFlowService.complete("raw-state", "12345678")).thenReturn(completion());
        when(courseCohortRepository.findUnscopedByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.empty());

        service.completeInstallation("raw-state", "12345678", "install");

        ArgumentCaptor<CourseIntegration> captor = ArgumentCaptor.forClass(CourseIntegration.class);
        verify(courseIntegrationRepository).save(captor.capture());
        CourseIntegration saved = captor.getValue();
        assertThat(saved.getOrganizationName()).isEqualTo("Canonical-Org");
        assertThat(saved.getInstallationId()).isEqualTo("12345678");
        assertThat(saved.getProviderType()).isEqualTo("GITHUB");
        assertThat(saved.isActive()).isTrue();
        assertThat(saved.getCredentialRef()).isNull();
        assertThat(saved.getCreatedUser()).isEqualTo(USER_ID);
        assertThat(saved.getLastUpdatedUser()).isEqualTo(USER_ID);
        assertThat(saved.getCourseCohort()).isSameAs(cohort);
        verify(installationVerifier).verify(12345678L, TestOrganization.ID);
    }

    @Test
    void completeInstallation_updatesExistingIntegrationAndPreservesItsCredentialReference() {
        CourseCohort cohort = activeCohort();
        CourseIntegration integration = configuredIntegration();
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, "Canonical-Org", "Organization"));
        when(installationFlowService.complete("raw-state", "12345678")).thenReturn(completion());
        when(courseCohortRepository.findUnscopedByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(cohort));
        when(courseIntegrationRepository.findByCourseCohortIdAndProviderTypeAndActiveTrue(COHORT_ID, "GITHUB"))
                .thenReturn(Optional.of(integration));

        service.completeInstallation("raw-state", "12345678", "install");

        assertThat(integration.getOrganizationName()).isEqualTo("Canonical-Org");
        assertThat(integration.getInstallationId()).isEqualTo("12345678");
        assertThat(integration.getCredentialRef()).isEqualTo("vault:ref/123");
        assertThat(integration.getLastUpdatedUser()).isEqualTo(USER_ID);
        verify(courseIntegrationRepository).save(integration);
    }

    @Test
    void completeInstallation_terminalRejectionCancelsFlowAndNeverWrites() {
        GitHubAppInstallationVerificationException terminal =
                new GitHubAppInstallationVerificationException(HttpStatus.NOT_FOUND,
                        "installation_not_found_for_app",
                        "No se encontro una instalacion de esta GitHub App para ese ID", false);
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(terminal);

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isSameAs(terminal);

        verify(installationFlowService).cancelForCallback("raw-state");
        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_retryableRejectionLeavesFlowPendingAndNeverWrites() {
        GitHubAppInstallationVerificationException retryable =
                new GitHubAppInstallationVerificationException(HttpStatus.SERVICE_UNAVAILABLE,
                        "github_unavailable",
                        "GitHub no esta disponible en este momento", true);
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(retryable);

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isSameAs(retryable);

        verify(installationFlowService, never()).cancelForCallback(anyString());
        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_doesNotCallVerifierForAnInvalidState() {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state"))
                .thenThrow(new GitInstallationFlowException(Reason.UNKNOWN_STATE, "unknown"));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        verify(installationVerifier, never()).verify(anyLong(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = Reason.class, names = {"EXPIRED", "CANCELLED", "ALREADY_CONSUMED"})
    void completeInstallation_doesNotClaimOrCallVerifierForAnUnusableState(Reason reason) {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state"))
                .thenThrow(new GitInstallationFlowException(reason, "state is not usable"));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        verify(installationFlowService, never()).claimVerification(anyString(), anyLong());
        verify(installationVerifier, never()).verify(anyLong(), any());
        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_rejectsAMismatchedReturnedInstallationIdWithoutWriting() {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(99999999L, ORG_NAME, "Organization"));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isInstanceOf(GitHubAppInstallationVerificationException.class)
                .satisfies(exception -> {
                    GitHubAppInstallationVerificationException verification =
                            (GitHubAppInstallationVerificationException) exception;
                    assertThat(verification.getCode()).isEqualTo("github_installation_response_invalid");
                    assertThat(verification.isRetryable()).isTrue();
                });

        verify(installationFlowService, never()).cancelForCallback(anyString());
        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_rejectsANonOrganizationTargetWithoutWriting() {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, ORG_NAME, "User"));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isInstanceOf(GitHubAppInstallationVerificationException.class)
                .satisfies(exception -> assertThat(
                        ((GitHubAppInstallationVerificationException) exception).getCode())
                        .isEqualTo("github_installation_response_invalid"));

        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_rejectsABlankCanonicalOrganizationWithoutWriting() {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, "  ", "Organization"));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isInstanceOf(GitHubAppInstallationVerificationException.class);

        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_doesNotWriteWhenConcurrentReplayAlreadyConsumedTheFlow() {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, ORG_NAME, "Organization"));
        when(installationFlowService.complete("raw-state", "12345678"))
                .thenThrow(new GitInstallationFlowException(Reason.ALREADY_CONSUMED, "already consumed"));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));

        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_cancelsTheFlowWithoutPersistingWhenInstallationIdIsMissing() {
        when(installationAdapter.parseCallback(null, "cancel")).thenReturn(Optional.empty());

        service.completeInstallation("raw-state", null, "cancel");

        verify(installationFlowService).cancelForCallback("raw-state");
        verify(installationFlowService, never()).complete(any(), any());
        verify(installationVerifier, never()).verify(anyLong(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_mapsUnknownStateDuringCallbackCancellationToBadRequest() {
        when(installationAdapter.parseCallback(" ", "cancel")).thenReturn(Optional.empty());
        doThrow(new GitInstallationFlowException(Reason.UNKNOWN_STATE, "unknown"))
                .when(installationFlowService).cancelForCallback("raw-state");

        assertThatThrownBy(() -> service.completeInstallation("raw-state", " ", "cancel"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(exception -> assertThat(((ResponseStatusException) exception).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void completeInstallation_mapsInvalidInstallationIdToStableCodeAndCancelsWithoutVerifier() {
        when(installationAdapter.parseCallback("abc", "install"))
                .thenThrow(new GitHubAppInstallationException(
                        GitHubAppInstallationException.Reason.INVALID_INSTALLATION_ID));

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "abc", "install"))
                .isInstanceOf(GitHubAppInstallationVerificationException.class)
                .satisfies(exception -> {
                    GitHubAppInstallationVerificationException verification =
                            (GitHubAppInstallationVerificationException) exception;
                    assertThat(verification.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(verification.getCode()).isEqualTo("installation_id_invalid");
                    assertThat(verification.isRetryable()).isFalse();
                });

        verify(installationFlowService).cancelForCallback("raw-state");
        verify(installationFlowService, never()).complete(any(), any());
        verify(installationVerifier, never()).verify(anyLong(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 422})
    void completeInstallation_preservesTerminalFailureWhenCancellationCannotPersist(int status) {
        GitHubAppInstallationVerificationException terminal =
                new GitHubAppInstallationVerificationException(HttpStatus.valueOf(status),
                        status == 404 ? "installation_not_found_for_app" : "installation_target_not_organization",
                        "Rechazo seguro de la instalacion", false, "120");
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID)).thenThrow(terminal);
        doThrow(new DataAccessResourceFailureException("sensitive database diagnostic"))
                .when(installationFlowService).cancelForCallback("raw-state");

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "12345678", "install"))
                .isSameAs(terminal)
                .satisfies(failure -> {
                    GitHubAppInstallationVerificationException original =
                            (GitHubAppInstallationVerificationException) failure;
                    assertThat(original.getStatus().value()).isEqualTo(status);
                    assertThat(original.getMessage()).isEqualTo("Rechazo seguro de la instalacion");
                    assertThat(original.isRetryable()).isFalse();
                    assertThat(original.getRetryAfter()).isEqualTo("120");
                });
        verify(installationFlowService, never()).complete(any(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_preservesInvalidLocalIdWhenCancellationCannotPersist() {
        when(installationAdapter.parseCallback("abc", "install"))
                .thenThrow(new GitHubAppInstallationException(
                        GitHubAppInstallationException.Reason.INVALID_INSTALLATION_ID));
        doThrow(new DataAccessResourceFailureException("sensitive database diagnostic"))
                .when(installationFlowService).cancelForCallback("raw-state");

        assertThatThrownBy(() -> service.completeInstallation("raw-state", "abc", "install"))
                .isInstanceOf(GitHubAppInstallationVerificationException.class)
                .satisfies(failure -> {
                    GitHubAppInstallationVerificationException original =
                            (GitHubAppInstallationVerificationException) failure;
                    assertThat(original.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(original.getCode()).isEqualTo("installation_id_invalid");
                    assertThat(original.getMessage()).isEqualTo("installation_id debe ser un numero positivo");
                    assertThat(original.isRetryable()).isFalse();
                });
        verify(installationVerifier, never()).verify(anyLong(), any());
        verify(courseIntegrationRepository, never()).save(any());
    }

    @Test
    void completeInstallation_acceptsExactly200CharactersAfterTrimming() {
        when(installationAdapter.parseCallback("12345678", "install")).thenReturn(Optional.of(callback()));
        when(installationFlowService.requirePending("raw-state")).thenReturn(pendingFlow());
        when(installationVerifier.verify(12345678L, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(12345678L, "  " + "x".repeat(200) + "  ",
                        "Organization"));
        when(installationFlowService.complete("raw-state", "12345678")).thenReturn(completion());
        when(courseCohortRepository.findUnscopedByIdAndActiveTrue(COHORT_ID)).thenReturn(Optional.of(activeCohort()));

        service.completeInstallation("raw-state", "12345678", "install");

        ArgumentCaptor<CourseIntegration> captor = ArgumentCaptor.forClass(CourseIntegration.class);
        verify(courseIntegrationRepository).save(captor.capture());
        assertThat(captor.getValue().getOrganizationName()).isEqualTo("x".repeat(200));
    }

    private CourseCohort activeCohort() {
        return CourseCohort.builder()
                .id(COHORT_ID)
                .courseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID))
                .active(true)
                .status(CohortStatus.ACTIVE)
                .build();
    }

    private GitHubAppInstallationAdapter.Callback callback() {
        return new GitHubAppInstallationAdapter.Callback(
                12345678L, GitHubAppInstallationAdapter.SetupAction.INSTALL);
    }

    private PendingFlow pendingFlow() {
        return new PendingFlow(UUID.randomUUID(), COHORT_ID, USER_ID, "GITHUB");
    }

    private Completion completion() {
        return new Completion(UUID.randomUUID(), COHORT_ID, USER_ID, "GITHUB", "12345678");
    }

    private CourseIntegration configuredIntegration() {
        return CourseIntegration.builder()
                .id(UUID.randomUUID())
                .providerType("GITHUB")
                .organizationName(ORG_NAME)
                .installationId("111")
                .credentialRef("vault:ref/123")
                .active(true)
                .build();
    }

    private CohortMembership membership(CohortStatus status, boolean canWrite) {
        return new CohortMembership(COHORT_ID, status, CohortMembershipRole.PROFESSOR, true, canWrite);
    }
}

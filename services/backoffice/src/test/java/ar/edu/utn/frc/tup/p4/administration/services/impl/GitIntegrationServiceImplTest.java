package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.ResolvedGitIntegrationDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.StartInstallationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationIdempotency;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationIdempotencyId;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationStatus;
import ar.edu.utn.frc.tup.p4.administration.entities.GitProvider;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationAlreadyLinkedException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.administration.mappers.GitIntegrationMapper;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitIntegrationIdempotencyRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitIntegrationRepository;
import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.administration.services.audit.GitIntegrationAuditor;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.GitIntegrationProperties;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the organization-scoped Git integration rules.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for GitIntegrationServiceImpl")
class GitIntegrationServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-17T15:00:00Z");
    private static final Instant EXPIRES_AT = NOW.plus(Duration.ofMinutes(15));
    private static final String STATE = "state-value";
    private static final long INSTALLATION_ID = 12345678L;
    private static final String ADMIN = "admin-1";
    private static final String KEY = "6f1c5d2e-0000-4000-8000-000000000001";
    private static final String HASH_DISABLE = "hash-disable";
    private static final String HASH_ENABLE = "hash-enable";
    /** Valid relative frontend route. */
    private static final String RETURN_PATH = "/o/tup/admin/settings";

    /** Tenant A of the tests. */
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Tenant B of the tests. */
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Mock
    private GitInstallationFlowService flowService;

    @Mock
    private GitIntegrationRepository integrationRepository;

    @Mock
    private GitIntegrationIdempotencyRepository idempotencyRepository;

    @Mock
    private InstallationStateCodec stateCodec;

    @Mock
    private GitInstallationVerifier verifier;

    @Mock
    private PlatformTransactionManager transactionManager;

    /** Success-only audit collaborator. */
    @Mock
    private GitIntegrationAuditor auditor;

    /** Isolated DTO mapper. */
    @Mock
    private GitIntegrationMapper mapper;

    /** Non-secret provider settings. */
    @Mock
    private GitIntegrationProperties properties;

    /** Deterministic source of time. */
    @Mock
    private Clock clock;

    /** Service under test with every collaborator isolated. */
    @InjectMocks
    private GitIntegrationServiceImpl service;

    /** Common optional settings consumed by the independent flow scenarios. */
    @BeforeEach
    void setUp() {
        lenient().when(properties.getAppSlug()).thenReturn("tpi-templates");
        lenient().when(properties.getInstallBaseUrl()).thenReturn("https://github.com");
        lenient().when(properties.getApiBaseUrl()).thenReturn("https://api.github.com");
        lenient().when(clock.instant()).thenReturn(NOW);
    }

    private GitIntegration integration(UUID organizationId, boolean enabled, GitIntegrationStatus status) {
        return GitIntegration.builder()
                .organizationId(organizationId)
                .provider(GitProvider.GITHUB)
                .organization("challenge-templates-dev")
                .apiBaseUrl("https://api.github.com")
                .installationId(INSTALLATION_ID)
                .enabled(enabled)
                .status(status)
                .createdAt(NOW.minusSeconds(60))
                .updatedAt(NOW.minusSeconds(60))
                .version(0L)
                .build();
    }

    private VerifiedGitInstallationDto verified(long installationId) {
        return new VerifiedGitInstallationDto(installationId, "challenge-templates-dev", "Organization");
    }

    private GitIntegrationIdempotency cached(UUID organizationId, String requestHash) {
        return GitIntegrationIdempotency.builder()
                .organizationId(organizationId).id(KEY).requestHash(requestHash)
                .createdAt(NOW.minusSeconds(60)).build();
    }

    /** Provides a transaction for callback atomicity tests. */
    private void givenTransaction() {
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    /** Supplies administrative views without invoking the production mapper. */
    private void givenResponseMapping() {
        when(mapper.toResponse(any())).thenAnswer(invocation -> {
            GitIntegration source = invocation.getArgument(0);
            return GitIntegrationResponseDto.builder().organizationId(source.getOrganizationId())
                    .provider(source.getProvider().name()).organization(source.getOrganization())
                    .apiBaseUrl(source.getApiBaseUrl()).installationId(source.getInstallationId())
                    .enabled(source.isEnabled()).status(source.getStatus().name())
                    .updatedAt(source.getUpdatedAt()).build();
        });
    }

    /** Simulates only the verified fields owned by the mapper. */
    private void givenVerifiedMapping() {
        doAnswer(invocation -> {
            GitIntegration target = invocation.getArgument(0);
            VerifiedGitInstallationDto source = invocation.getArgument(1);
            target.setInstallationId(source.getInstallationId());
            return null;
        }).when(mapper).applyVerifiedInstallation(any(), any());
    }

    /** Covers the successful enabling branch and its exact success point. */
    @Test
    @DisplayName("Enabling an ACTIVE integration audits after persistence")
    void updateEnabled_enable_recordsOnceAfterSave() {
        // GIVEN
        GitIntegration current = integration(ORGANIZATION_A, false, GitIntegrationStatus.ACTIVE);
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.of(current));
        when(integrationRepository.saveAndFlush(current)).thenReturn(current);
        // WHEN
        service.updateEnabled(ORGANIZATION_A, true, KEY, ADMIN);
        // THEN
        InOrder order = inOrder(integrationRepository, auditor);
        order.verify(integrationRepository).saveAndFlush(current);
        order.verify(auditor).enabledChanged(current, false);
    }

    /** Audit errors must escape the declarative switch transaction. */
    @Test
    @DisplayName("Switch audit failure propagates without remembering the idempotency key")
    void updateEnabled_auditFailure_propagatesWithoutCaching() {
        // GIVEN
        GitIntegration current = integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE);
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.of(current));
        when(integrationRepository.saveAndFlush(current)).thenReturn(current);
        IllegalStateException failure = new IllegalStateException("Audit unavailable");
        doThrow(failure).when(auditor).enabledChanged(current, true);
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.updateEnabled(ORGANIZATION_A, false, KEY, ADMIN));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(mapper);
        verify(idempotencyRepository, never()).save(any());
    }

    /** The callback audit shares the transaction consuming the state. */
    @Test
    @DisplayName("Callback audit failure rolls back the installation transaction")
    void completeInstallation_auditFailure_rollsBack() {
        // GIVEN
        givenTransaction();
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        when(flowService.complete(STATE, INSTALLATION_ID))
                .thenReturn(new GitInstallationFlowService.Completion(ORGANIZATION_A, ADMIN));
        IllegalStateException failure = new IllegalStateException("Audit unavailable");
        doThrow(failure).when(auditor).installationCompleted(any(), any(), any());
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));
        // THEN
        assertSame(failure, thrown);
        verify(transactionManager).rollback(any());
        verify(transactionManager, never()).commit(any());
        verify(flowService, never()).cancelForCallback(any());
    }

    /** Replayed states are rejected before verification or recording. */
    @Test
    @DisplayName("Replayed callback state never records another audit entry")
    void completeInstallation_replayedState_neverAudits() {
        // GIVEN
        doThrow(new BusinessConflictException(GitInstallationFlowService.INVALID_STATE_MESSAGE))
                .when(flowService).requirePending(STATE);
        // WHEN
        assertThrows(BusinessConflictException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));
        // THEN
        verifyNoInteractions(auditor, verifier, integrationRepository, transactionManager);
    }

    /** Persistence failures cannot produce audit rows. */
    @Test
    @DisplayName("Switch persistence failure never invokes the auditor")
    void updateEnabled_persistenceFailure_neverAudits() {
        // GIVEN
        GitIntegration current = integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE);
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.of(current));
        when(integrationRepository.saveAndFlush(current))
                .thenThrow(new DataIntegrityViolationException("Persistence unavailable"));
        // WHEN
        assertThrows(DataIntegrityViolationException.class,
                () -> service.updateEnabled(ORGANIZATION_A, false, KEY, ADMIN));
        // THEN
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("startInstallation stores only the state hash, the tenant and the validated return path")
    void startInstallation_valid_storesHashTenantAndReturnPath() {
        // GIVEN
        when(flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH))
                .thenReturn(new GitInstallationFlowService.StartResult(STATE, EXPIRES_AT));

        // WHEN
        StartInstallationResponseDto response = service.startInstallation(ORGANIZATION_A, ADMIN, RETURN_PATH);

        // THEN
        verify(flowService).validateReturnPath(RETURN_PATH);
        verify(flowService).start(ORGANIZATION_A, ADMIN, RETURN_PATH);
        assertEquals("https://github.com/apps/tpi-templates/installations/new?state=" + STATE,
                response.getAuthorizationUrl());
        assertEquals(EXPIRES_AT, response.getExpiresAt());
    }

    @Test
    @DisplayName("startInstallation rejects an invalid return path before creating a flow")
    void startInstallation_invalidReturnPath_throwsBadRequest() {
        // GIVEN
        doThrow(new BackofficeException(HttpStatus.BAD_REQUEST, "return_path invalid"))
                .when(flowService).validateReturnPath("https://evil.example/x");

        // WHEN / THEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.startInstallation(ORGANIZATION_A, ADMIN, "https://evil.example/x"));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        verify(flowService, never()).start(any(), any(), any());
    }

    @Test
    @DisplayName("startInstallation answers 409 while the same tenant has another installation pending")
    void startInstallation_pending_throwsConflict() {
        // GIVEN
        when(flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH)).thenThrow(new BusinessConflictException(
                GitInstallationFlowService.PENDING_FLOW_MESSAGE));

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.startInstallation(ORGANIZATION_A, ADMIN, RETURN_PATH));

        assertEquals(GitInstallationFlowService.PENDING_FLOW_MESSAGE, thrown.getReason());
    }

    @Test
    @DisplayName("startInstallation answers 503 when the GitHub App slug is not configured")
    void startInstallation_noSlug_throwsServiceUnavailable() {
        // GIVEN
        when(properties.getAppSlug()).thenReturn(" ");

        // WHEN / THEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.startInstallation(ORGANIZATION_A, ADMIN, RETURN_PATH));

        assertEquals(503, thrown.getStatusCode().value());
        assertEquals("The GitHub App is not configured for this environment", thrown.getReason());
        verify(flowService).validateReturnPath(RETURN_PATH);
        verify(flowService, never()).start(any(), any(), any());
    }

    @Test
    @DisplayName("completeInstallation verifies, consumes and creates an ACTIVE integration for the flow tenant")
    void completeInstallation_firstInstall_createsActiveIntegrationForFlowTenant() {
        // GIVEN
        givenVerifiedMapping();
        givenTransaction();
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        when(flowService.complete(STATE, INSTALLATION_ID))
                .thenReturn(new GitInstallationFlowService.Completion(ORGANIZATION_A, ADMIN));
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.empty());

        // WHEN
        service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE);

        // THEN
        verify(flowService).requirePending(STATE);
        verify(flowService).claimVerification(STATE, INSTALLATION_ID);
        verify(verifier).verify(INSTALLATION_ID);
        verify(flowService).complete(STATE, INSTALLATION_ID);
        ArgumentCaptor<GitIntegration> captor = ArgumentCaptor.forClass(GitIntegration.class);
        verify(integrationRepository).saveAndFlush(captor.capture());
        GitIntegration saved = captor.getValue();
        assertEquals(ORGANIZATION_A, saved.getOrganizationId());
        assertEquals(GitProvider.GITHUB, saved.getProvider());
        assertEquals("challenge-templates-dev", saved.getOrganization());
        assertEquals("https://api.github.com", saved.getApiBaseUrl());
        assertEquals(INSTALLATION_ID, saved.getInstallationId());
        assertEquals(GitIntegrationStatus.ACTIVE, saved.getStatus());
        assertTrue(saved.isEnabled());
        assertEquals(ADMIN, saved.getCreatedBy());
        assertEquals(ADMIN, saved.getUpdatedBy());
        InOrder order = inOrder(integrationRepository, auditor, transactionManager);
        order.verify(integrationRepository).saveAndFlush(saved);
        order.verify(auditor).installationCompleted(saved, null, ADMIN);
        order.verify(transactionManager).commit(any());
    }

    @Test
    @DisplayName("completeInstallation replaces only the flow tenant link and keeps its switch")
    void completeInstallation_existingIntegration_updatesLinkKeepsSwitch() {
        // GIVEN
        givenVerifiedMapping();
        givenTransaction();
        GitIntegration existing = integration(ORGANIZATION_A, false, GitIntegrationStatus.DISABLED);
        existing.setOrganization("previous-organization");
        when(verifier.verify(99L)).thenReturn(verified(99L));
        when(flowService.complete(STATE, 99L))
                .thenReturn(new GitInstallationFlowService.Completion(ORGANIZATION_A, ADMIN));
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.of(existing));

        // WHEN
        service.completeInstallation("99", STATE);

        // THEN
        verify(integrationRepository).saveAndFlush(existing);
        assertEquals(99L, existing.getInstallationId());
        assertFalse(existing.isEnabled(), "A new installation does not silently re-enable the integration");
        assertEquals(GitIntegrationStatus.ACTIVE, existing.getStatus());
        assertEquals(NOW, existing.getUpdatedAt());
        verify(auditor).installationCompleted(existing,
                Map.of("enabled", false, "status", "DISABLED", "organization", "previous-organization"), ADMIN);
        verify(integrationRepository, never()).findByOrganizationId(ORGANIZATION_B);
    }

    @Test
    @DisplayName("completeInstallation rejects an installation already linked to another organization")
    void completeInstallation_installationAlreadyLinkedToAnotherOrganization_returnsConflict() {
        // GIVEN
        givenTransaction();
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        when(flowService.complete(STATE, INSTALLATION_ID))
                .thenReturn(new GitInstallationFlowService.Completion(ORGANIZATION_B, ADMIN));
        when(integrationRepository.findByInstallationId(INSTALLATION_ID))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE)));

        // WHEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        // THEN
        assertEquals("The GitHub installation is already linked to another organization", thrown.getReason());
        verify(integrationRepository, never()).saveAndFlush(any());
        verify(flowService).cancelForCallback(STATE);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("completeInstallation maps a concurrent installation uniqueness race to conflict")
    void completeInstallation_concurrentInstallationClaim_returnsConflict() {
        // GIVEN
        givenTransaction();
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        when(flowService.complete(STATE, INSTALLATION_ID))
                .thenReturn(new GitInstallationFlowService.Completion(ORGANIZATION_B, ADMIN));
        when(integrationRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate",
                new ConstraintViolationException("duplicate installation", new SQLException("duplicate"),
                        "uq_git_integration_installation_id")));

        // WHEN
        GitInstallationAlreadyLinkedException thrown = assertThrows(GitInstallationAlreadyLinkedException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        // THEN
        assertEquals("The GitHub installation is already linked to another organization", thrown.getReason());
        verify(transactionManager).rollback(any());
        verify(flowService).cancelForCallback(STATE);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("completeInstallation rejects a non-numeric id, cancels the flow and never verifies")
    void completeInstallation_nonNumericInstallationId_cancelsAndThrowsBadRequest() {
        // WHEN / THEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation("abc", STATE));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatus());
        assertEquals("installation_id_invalid", thrown.getCode());
        assertFalse(thrown.isRetryable());
        InOrder order = inOrder(flowService);
        order.verify(flowService).requirePending(STATE);
        order.verify(flowService).cancelForCallback(STATE);
        verify(flowService, never()).claimVerification(any(), anyLong());
        verifyNoInteractions(verifier, transactionManager);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("An invalid state wins over a malformed id without cancelling or calling the verifier")
    void completeInstallation_invalidStateAndMalformedId_throwsConflictWithoutCancellation() {
        // GIVEN
        doThrow(new BusinessConflictException(GitInstallationFlowService.INVALID_STATE_MESSAGE))
                .when(flowService).requirePending(STATE);

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.completeInstallation("abc", STATE));

        assertEquals(GitInstallationFlowService.INVALID_STATE_MESSAGE, thrown.getReason());
        verify(flowService).requirePending(STATE);
        verify(flowService, never()).cancelForCallback(any());
        verify(flowService, never()).claimVerification(any(), anyLong());
        verifyNoInteractions(verifier, integrationRepository, transactionManager);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("completeInstallation rejects a zero id and cancels the flow")
    void completeInstallation_zeroInstallationId_cancelsAndThrowsBadRequest() {
        // WHEN / THEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation("0", STATE));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatus());
        verify(flowService).cancelForCallback(STATE);
        verifyNoInteractions(verifier);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("completeInstallation with an unknown state changes nothing")
    void completeInstallation_unknownState_throwsConflictWithoutChanges() {
        // GIVEN
        doThrow(new BusinessConflictException(GitInstallationFlowService.INVALID_STATE_MESSAGE))
                .when(flowService).requirePending(STATE);

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        assertEquals(GitInstallationFlowService.INVALID_STATE_MESSAGE, thrown.getReason());
        verifyNoInteractions(verifier, transactionManager);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("completeInstallation rejects a different id before the remote call")
    void completeInstallation_differentBoundId_neverVerifies() {
        // GIVEN
        doThrow(new BusinessConflictException(GitInstallationFlowService.INVALID_STATE_MESSAGE))
                .when(flowService).claimVerification(STATE, INSTALLATION_ID);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));
        verifyNoInteractions(verifier, transactionManager);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("A terminal verification failure cancels the flow and never persists")
    void completeInstallation_terminalVerificationFailure_cancelsFlow() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenThrow(new GitInstallationVerificationException(
                HttpStatus.UNPROCESSABLE_ENTITY, "installation_not_found_for_app",
                "No installation of this GitHub App was found for that id.", false));

        // WHEN / THEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        assertFalse(thrown.isRetryable());
        verify(flowService).cancelForCallback(STATE);
        verify(flowService, never()).complete(any(), anyLong());
        verifyNoInteractions(integrationRepository);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("A cancellation data-access failure preserves the original terminal error and the claim")
    void completeInstallation_terminalFailureCancellationDataAccess_failsWithOriginalError() {
        // GIVEN
        GitInstallationVerificationException original = new GitInstallationVerificationException(
                HttpStatus.UNPROCESSABLE_ENTITY, "installation_not_found_for_app",
                "No installation of this GitHub App was found for that id.", false);
        when(verifier.verify(INSTALLATION_ID)).thenThrow(original);
        doThrow(new DataAccessResourceFailureException("cleanup failed"))
                .when(flowService).cancelForCallback(STATE);

        // WHEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        // THEN
        assertSame(original, thrown);
        assertEquals("installation_not_found_for_app", thrown.getCode());
        verify(flowService, times(1)).claimVerification(STATE, INSTALLATION_ID);
        verify(flowService, never()).complete(any(), anyLong());
        verifyNoInteractions(integrationRepository, transactionManager);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("A cancellation commit failure preserves the original terminal error and the claim")
    void completeInstallation_terminalFailureCancellationCommit_failsWithOriginalError() {
        // GIVEN
        GitInstallationVerificationException original = new GitInstallationVerificationException(
                HttpStatus.UNPROCESSABLE_ENTITY, "installation_not_found_for_app",
                "No installation of this GitHub App was found for that id.", false);
        when(verifier.verify(INSTALLATION_ID)).thenThrow(original);
        doThrow(new TransactionSystemException("commit failed"))
                .when(flowService).cancelForCallback(STATE);

        // WHEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        // THEN
        assertSame(original, thrown);
        assertEquals("installation_not_found_for_app", thrown.getCode());
        verify(flowService, times(1)).claimVerification(STATE, INSTALLATION_ID);
        verify(flowService, never()).complete(any(), anyLong());
        verifyNoInteractions(integrationRepository, transactionManager);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("A retryable verification failure leaves the flow pending for a retry")
    void completeInstallation_retryableVerificationFailure_keepsFlow() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenThrow(new GitInstallationVerificationException(
                HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable",
                "The installation verification service is unavailable right now.", true, "30"));

        // WHEN / THEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        assertTrue(thrown.isRetryable());
        assertEquals("30", thrown.getRetryAfter());
        verify(flowService, never()).cancelForCallback(any());
        verify(flowService, never()).complete(any(), anyLong());
        verifyNoInteractions(integrationRepository);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("An inconsistent verified response is retryable and does not cancel the flow")
    void completeInstallation_inconsistentResponse_doesNotPersist() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(99L));

        // WHEN / THEN
        GitInstallationVerificationException thrown = assertThrows(GitInstallationVerificationException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));

        assertEquals("github_installation_response_invalid", thrown.getCode());
        assertTrue(thrown.isRetryable());
        verify(flowService, never()).cancelForCallback(any());
        verify(flowService, never()).complete(any(), anyLong());
        verifyNoInteractions(integrationRepository);
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("A persistence failure rolls back the consume and leaves the flow pending")
    void completeInstallation_persistenceFailure_rollsBack() {
        // GIVEN
        givenTransaction();
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        when(flowService.complete(STATE, INSTALLATION_ID))
                .thenReturn(new GitInstallationFlowService.Completion(ORGANIZATION_A, ADMIN));
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.empty());
        when(integrationRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("boom"));

        // WHEN / THEN
        assertThrows(DataIntegrityViolationException.class,
                () -> service.completeInstallation(String.valueOf(INSTALLATION_ID), STATE));
        verify(transactionManager).rollback(any());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("find answers 404 when the tenant has no integration")
    void find_notConfigured_throwsNotFound() {
        // GIVEN
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.empty());

        // WHEN / THEN
        ResourceNotFoundException thrown = assertThrows(ResourceNotFoundException.class,
                () -> service.find(ORGANIZATION_A));

        assertEquals("The organization Git integration is not configured", thrown.getReason());
    }

    @Test
    @DisplayName("find maps only the integration of the requested tenant")
    void find_configured_returnsAdministrativeViewOfTheTenant() {
        // GIVEN
        givenResponseMapping();
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE)));

        // WHEN
        GitIntegrationResponseDto response = service.find(ORGANIZATION_A);

        // THEN
        assertEquals(ORGANIZATION_A, response.getOrganizationId());
        assertEquals("GITHUB", response.getProvider());
        assertEquals("challenge-templates-dev", response.getOrganization());
        assertEquals("https://api.github.com", response.getApiBaseUrl());
        assertEquals(INSTALLATION_ID, response.getInstallationId());
        assertTrue(response.isEnabled());
        assertEquals("ACTIVE", response.getStatus());
        assertEquals(NOW.minusSeconds(60), response.getUpdatedAt());
        verify(integrationRepository, never()).findByOrganizationId(ORGANIZATION_B);
    }

    @Test
    @DisplayName("resolve maps the tenant technical view only when ACTIVE and enabled")
    void resolve_activeAndEnabled_returnsTechnicalViewOfTheTenant() {
        // GIVEN
        ResolvedGitIntegrationDto expected = ResolvedGitIntegrationDto.builder()
                .organizationId(ORGANIZATION_A).provider("GITHUB").organization("challenge-templates-dev")
                .apiBaseUrl("https://api.github.com").installationId(INSTALLATION_ID).build();
        when(mapper.toResolved(any())).thenReturn(expected);
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE)));

        // WHEN
        ResolvedGitIntegrationDto response = service.resolve(ORGANIZATION_A);

        // THEN
        assertEquals(ORGANIZATION_A, response.getOrganizationId());
        assertEquals("GITHUB", response.getProvider());
        assertEquals("challenge-templates-dev", response.getOrganization());
        assertEquals("https://api.github.com", response.getApiBaseUrl());
        assertEquals(INSTALLATION_ID, response.getInstallationId());
    }

    @Test
    @DisplayName("resolve answers 409 when the tenant integration is disabled")
    void resolve_disabled_throwsConflict() {
        // GIVEN
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, false, GitIntegrationStatus.ACTIVE)));

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.resolve(ORGANIZATION_A));

        assertEquals("The organization Git integration is not ready to operate", thrown.getReason());
    }

    @Test
    @DisplayName("resolve answers 404 when the other tenant has the only integration")
    void resolve_otherTenantOnly_returnsNotFound() {
        // GIVEN
        when(integrationRepository.findByOrganizationId(ORGANIZATION_B)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertThrows(ResourceNotFoundException.class, () -> service.resolve(ORGANIZATION_B));
        verify(integrationRepository).findByOrganizationId(ORGANIZATION_B);
    }

    @Test
    @DisplayName("updateEnabled disables the tenant integration and remembers the tenant plus key")
    void updateEnabled_disable_savesAndRemembersTenantAndKey() {
        // GIVEN
        givenResponseMapping();
        GitIntegration current = integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE);
        when(stateCodec.hash("enabled=false")).thenReturn(HASH_DISABLE);
        when(idempotencyRepository.findById(new GitIntegrationIdempotencyId(ORGANIZATION_A, KEY)))
                .thenReturn(Optional.empty());
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A)).thenReturn(Optional.of(current));
        when(integrationRepository.saveAndFlush(current)).thenReturn(current);

        // WHEN
        GitIntegrationResponseDto response = service.updateEnabled(ORGANIZATION_A, false, KEY, ADMIN);

        // THEN
        assertFalse(response.isEnabled());
        assertEquals(ADMIN, current.getUpdatedBy());
        InOrder order = inOrder(integrationRepository, auditor);
        order.verify(integrationRepository).saveAndFlush(current);
        order.verify(auditor).enabledChanged(current, true);
        ArgumentCaptor<GitIntegrationIdempotency> captor = ArgumentCaptor.forClass(GitIntegrationIdempotency.class);
        verify(idempotencyRepository).save(captor.capture());
        assertEquals(ORGANIZATION_A, captor.getValue().getOrganizationId());
        assertEquals(KEY, captor.getValue().getId());
        assertEquals(HASH_DISABLE, captor.getValue().getRequestHash());
        verify(idempotencyRepository, never()).findById(new GitIntegrationIdempotencyId(ORGANIZATION_B, KEY));
    }

    @Test
    @DisplayName("updateEnabled with the value it already has does not write the integration")
    void updateEnabled_sameValue_doesNotSaveIntegration() {
        // GIVEN
        givenResponseMapping();
        when(stateCodec.hash("enabled=true")).thenReturn(HASH_ENABLE);
        when(idempotencyRepository.findById(new GitIntegrationIdempotencyId(ORGANIZATION_A, KEY)))
                .thenReturn(Optional.empty());
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, true, GitIntegrationStatus.ACTIVE)));

        // WHEN
        GitIntegrationResponseDto response = service.updateEnabled(ORGANIZATION_A, true, KEY, ADMIN);

        // THEN
        assertTrue(response.isEnabled());
        verify(integrationRepository, never()).saveAndFlush(any());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("updateEnabled refuses to enable an integration that is not ACTIVE")
    void updateEnabled_enableNonActive_throwsConflict() {
        // GIVEN
        when(stateCodec.hash("enabled=true")).thenReturn(HASH_ENABLE);
        when(idempotencyRepository.findById(new GitIntegrationIdempotencyId(ORGANIZATION_A, KEY)))
                .thenReturn(Optional.empty());
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, false, GitIntegrationStatus.DISABLED)));

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.updateEnabled(ORGANIZATION_A, true, KEY, ADMIN));

        assertEquals("The integration is not ACTIVE, so it cannot be enabled", thrown.getReason());
        verify(idempotencyRepository, never()).save(any());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("updateEnabled replays the same key and body of the tenant with the current state")
    void updateEnabled_sameKeySameBody_returnsCurrentStateWithoutWriting() {
        // GIVEN
        givenResponseMapping();
        when(stateCodec.hash("enabled=false")).thenReturn(HASH_DISABLE);
        when(idempotencyRepository.findById(new GitIntegrationIdempotencyId(ORGANIZATION_A, KEY)))
                .thenReturn(Optional.of(cached(ORGANIZATION_A, HASH_DISABLE)));
        when(integrationRepository.findByOrganizationId(ORGANIZATION_A))
                .thenReturn(Optional.of(integration(ORGANIZATION_A, false, GitIntegrationStatus.ACTIVE)));

        // WHEN
        GitIntegrationResponseDto response = service.updateEnabled(ORGANIZATION_A, false, KEY, ADMIN);

        // THEN
        assertFalse(response.isEnabled());
        verify(integrationRepository, never()).saveAndFlush(any());
        verify(idempotencyRepository, never()).save(any());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("The same key with another body inside one tenant is a conflict")
    void updateEnabled_sameKeyDifferentBody_throwsConflict() {
        // GIVEN
        when(stateCodec.hash("enabled=true")).thenReturn(HASH_ENABLE);
        when(idempotencyRepository.findById(new GitIntegrationIdempotencyId(ORGANIZATION_A, KEY)))
                .thenReturn(Optional.of(cached(ORGANIZATION_A, HASH_DISABLE)));

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.updateEnabled(ORGANIZATION_A, true, KEY, ADMIN));

        assertEquals("The Idempotency-Key was already used with a different request", thrown.getReason());
        verifyNoInteractions(auditor);
    }

    @Test
    @DisplayName("The same key in another tenant is never reused")
    void updateEnabled_sameKeyOtherTenant_usesTheOtherTenantEntry() {
        // GIVEN
        when(stateCodec.hash("enabled=false")).thenReturn(HASH_DISABLE);
        when(idempotencyRepository.findById(new GitIntegrationIdempotencyId(ORGANIZATION_B, KEY)))
                .thenReturn(Optional.empty());
        when(integrationRepository.findByOrganizationId(ORGANIZATION_B))
                .thenReturn(Optional.of(integration(ORGANIZATION_B, true, GitIntegrationStatus.ACTIVE)));
        when(integrationRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        // WHEN
        service.updateEnabled(ORGANIZATION_B, false, KEY, ADMIN);

        // THEN
        ArgumentCaptor<GitIntegrationIdempotency> captor = ArgumentCaptor.forClass(GitIntegrationIdempotency.class);
        verify(idempotencyRepository).save(captor.capture());
        assertEquals(ORGANIZATION_B, captor.getValue().getOrganizationId());
        verify(idempotencyRepository, never()).findById(new GitIntegrationIdempotencyId(ORGANIZATION_A, KEY));
    }
}

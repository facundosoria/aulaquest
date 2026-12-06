package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.GitInstallationFlow;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.configs.GitIntegrationProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of the transactional state lifecycle, now scoped by organization.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for GitInstallationFlowService")
class GitInstallationFlowServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-24T15:00:00Z");
    private static final String STATE = "state-value";
    private static final String STATE_HASH = "hash-of-state";
    private static final String ADMIN = "admin-1";
    private static final long INSTALLATION_ID = 12345678L;
    /** Tenant A of the tests. */
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Tenant B of the tests. */
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Valid relative frontend route. */
    private static final String RETURN_PATH = "/o/tup/admin/settings";

    @Mock
    private GitInstallationFlowRepository flowRepository;

    @Mock
    private InstallationStateCodec stateCodec;

    private GitInstallationFlowService service;

    @BeforeEach
    void setUp() {
        GitIntegrationProperties properties = new GitIntegrationProperties();
        properties.setStateTtl(Duration.ofMinutes(15));
        service = new GitInstallationFlowService(flowRepository, stateCodec, properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private GitInstallationFlow pendingFlow(Long verificationId) {
        return GitInstallationFlow.builder()
                .organizationId(ORGANIZATION_A)
                .stateHash(STATE_HASH)
                .requestedBy(ADMIN)
                .returnPath(RETURN_PATH)
                .expiresAt(NOW.plusSeconds(60))
                .verificationInstallationId(verificationId)
                .build();
    }

    @Test
    @DisplayName("start stores the tenant, the hash and the validated return path")
    void start_valid_storesTenantHashAndReturnPath() {
        // GIVEN
        when(stateCodec.generate()).thenReturn(STATE);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);

        // WHEN
        GitInstallationFlowService.StartResult result = service.start(ORGANIZATION_A, ADMIN, RETURN_PATH);

        // THEN
        ArgumentCaptor<GitInstallationFlow> captor = ArgumentCaptor.forClass(GitInstallationFlow.class);
        verify(flowRepository).expirePendingFlows(ORGANIZATION_A, NOW);
        verify(flowRepository).saveAndFlush(captor.capture());
        GitInstallationFlow saved = captor.getValue();
        assertEquals(ORGANIZATION_A, saved.getOrganizationId());
        assertEquals(STATE_HASH, saved.getStateHash());
        assertEquals(RETURN_PATH, saved.getReturnPath());
        assertNull(saved.getVerificationInstallationId());
        assertEquals(ADMIN, saved.getRequestedBy());
        assertEquals(NOW.plus(Duration.ofMinutes(15)), saved.getExpiresAt());
        assertEquals(STATE, result.state());
        assertEquals(saved.getExpiresAt(), result.expiresAt());
    }

    @Test
    @DisplayName("start accepts an absent return path")
    void start_absentReturnPath_startsWithoutPath() {
        // GIVEN
        when(stateCodec.generate()).thenReturn(STATE);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);

        // WHEN
        service.start(ORGANIZATION_A, ADMIN, null);

        // THEN
        ArgumentCaptor<GitInstallationFlow> captor = ArgumentCaptor.forClass(GitInstallationFlow.class);
        verify(flowRepository).saveAndFlush(captor.capture());
        assertNull(captor.getValue().getReturnPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://evil.example/o/tup/admin/settings",
            "//evil.example/o/tup/admin/settings",
            "/o/tup/admin/settings?x=1",
            "/o/tup/admin/settings#fragment",
            "/o/tup/../admin/settings",
            "/o//admin/settings",
            "/o/TUP/admin/settings",
            "/o/tup/admin/settings/",
            "/o/tup/other",
            "/o/tup/admin/git-integration",
            "/o/tup/admin/settings%2f..%2f",
            "o/tup/admin/settings",
            "\\o\\tup\\admin\\settings"
    })
    @DisplayName("start rejects any return path outside the strict allowlist")
    void start_invalidReturnPath_throwsBadRequest(String returnPath) {
        // WHEN / THEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.start(ORGANIZATION_A, ADMIN, returnPath));

        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
        verifyNoInteractions(flowRepository, stateCodec);
    }

    @Test
    @DisplayName("start answers 409 while the same tenant has a pending flow")
    void start_pendingForSameTenant_throwsConflict() {
        // GIVEN
        when(flowRepository.existsByOrganizationIdAndConsumedAtIsNullAndExpiresAtAfter(
                ORGANIZATION_A, NOW)).thenReturn(true);

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.start(ORGANIZATION_A, ADMIN, RETURN_PATH));

        assertEquals(GitInstallationFlowService.PENDING_FLOW_MESSAGE, thrown.getReason());
        verify(flowRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("start lets two tenants have a pending flow at the same time")
    void start_pendingForOtherTenant_startsIndependently() {
        // GIVEN
        when(flowRepository.existsByOrganizationIdAndConsumedAtIsNullAndExpiresAtAfter(
                ORGANIZATION_A, NOW)).thenReturn(false);
        when(flowRepository.existsByOrganizationIdAndConsumedAtIsNullAndExpiresAtAfter(
                ORGANIZATION_B, NOW)).thenReturn(false);
        when(stateCodec.generate()).thenReturn(STATE);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);

        // WHEN
        service.start(ORGANIZATION_A, ADMIN, RETURN_PATH);
        service.start(ORGANIZATION_B, ADMIN, RETURN_PATH);

        // THEN
        verify(flowRepository).expirePendingFlows(ORGANIZATION_A, NOW);
        verify(flowRepository).expirePendingFlows(ORGANIZATION_B, NOW);
    }

    @Test
    @DisplayName("start answers 409 when a concurrent transaction wins the per-tenant index")
    void start_concurrentInsert_throwsConflict() {
        // GIVEN
        when(stateCodec.generate()).thenReturn(STATE);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.start(ORGANIZATION_A, ADMIN, RETURN_PATH));

        assertEquals(GitInstallationFlowService.PENDING_FLOW_MESSAGE, thrown.getReason());
    }

    @Test
    @DisplayName("returnPathFor returns the persisted path of a known state")
    void returnPathFor_knownState_returnsPath() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(null)));

        // WHEN / THEN
        assertEquals(RETURN_PATH, service.returnPathFor(STATE));
    }

    @Test
    @DisplayName("returnPathFor returns null for an unknown or malformed state without throwing")
    void returnPathFor_unknownOrMalformed_returnsNull() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(false);

        // WHEN / THEN
        assertNull(service.returnPathFor(STATE));
        assertNull(service.returnPathFor(null));
        verifyNoInteractions(flowRepository);
    }

    @Test
    @DisplayName("requirePending rejects a malformed state before touching the repository")
    void requirePending_malformedState_throwsConflict() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(false);

        // WHEN / THEN
        BusinessConflictException thrown = assertThrows(BusinessConflictException.class,
                () -> service.requirePending(STATE));

        assertEquals(GitInstallationFlowService.INVALID_STATE_MESSAGE, thrown.getReason());
        verifyNoInteractions(flowRepository);
    }

    @Test
    @DisplayName("requirePending rejects an unknown state")
    void requirePending_unknownState_throwsConflict() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.empty());

        // WHEN / THEN
        assertThrows(BusinessConflictException.class, () -> service.requirePending(STATE));
    }

    @Test
    @DisplayName("requirePending rejects an expired or consumed state")
    void requirePending_expiredOrConsumed_throwsConflict() {
        // GIVEN
        GitInstallationFlow consumed = pendingFlow(null);
        consumed.setConsumedAt(NOW);
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(consumed));

        // WHEN / THEN
        assertThrows(BusinessConflictException.class, () -> service.requirePending(STATE));
    }

    @Test
    @DisplayName("claimVerification binds a fresh state and allows the same id again")
    void claimVerification_valid_bindsAndAllowsSameId() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(null)));
        when(flowRepository.claimVerificationIfPending(STATE_HASH, INSTALLATION_ID, NOW)).thenReturn(1);

        // WHEN
        service.claimVerification(STATE, INSTALLATION_ID);

        // THEN
        verify(flowRepository).claimVerificationIfPending(STATE_HASH, INSTALLATION_ID, NOW);
    }

    @Test
    @DisplayName("claimVerification rejects a different id atomically")
    void claimVerification_differentId_throwsConflict() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(99L)));
        when(flowRepository.claimVerificationIfPending(STATE_HASH, INSTALLATION_ID, NOW)).thenReturn(0);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> service.claimVerification(STATE, INSTALLATION_ID));
    }

    @Test
    @DisplayName("claimVerification rejects a non-positive id before touching the state")
    void claimVerification_nonPositiveId_throwsIllegalArgument() {
        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> service.claimVerification(STATE, 0L));
        verifyNoInteractions(flowRepository, stateCodec);
    }

    @Test
    @DisplayName("complete consumes a state bound to the same id and returns tenant and actor")
    void complete_valid_consumesAndReturnsTenantAndActor() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(INSTALLATION_ID)));
        when(flowRepository.consume(STATE_HASH, INSTALLATION_ID, NOW)).thenReturn(1);

        // WHEN
        GitInstallationFlowService.Completion completion = service.complete(STATE, INSTALLATION_ID);

        // THEN
        assertEquals(ORGANIZATION_A, completion.organizationId());
        assertEquals(ADMIN, completion.requestedBy());
        verify(flowRepository).consume(STATE_HASH, INSTALLATION_ID, NOW);
    }

    @Test
    @DisplayName("complete rejects an unbound or differently bound state before consuming")
    void complete_unboundOrDifferentId_throwsConflict() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(99L)));

        // WHEN / THEN
        assertThrows(BusinessConflictException.class, () -> service.complete(STATE, INSTALLATION_ID));
        verify(flowRepository, never()).consume(any(), any(), any());
    }

    @Test
    @DisplayName("complete answers 409 when a concurrent callback consumed the state")
    void complete_concurrentConsume_throwsConflict() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(INSTALLATION_ID)));
        when(flowRepository.consume(STATE_HASH, INSTALLATION_ID, NOW)).thenReturn(0);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class, () -> service.complete(STATE, INSTALLATION_ID));
    }

    @Test
    @DisplayName("cancelForCallback invalidates the state")
    void cancelForCallback_valid_cancels() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.cancel(STATE_HASH, NOW)).thenReturn(1);

        // WHEN
        service.cancelForCallback(STATE);

        // THEN
        verify(flowRepository).cancel(STATE_HASH, NOW);
    }

    @Test
    @DisplayName("cancelForCallback rejects a malformed state")
    void cancelForCallback_malformed_throwsConflict() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(false);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class, () -> service.cancelForCallback(STATE));
        verifyNoInteractions(flowRepository);
    }

    @Test
    @DisplayName("belongsToThisService returns false for a null state without throwing")
    void belongsToThisService_nullState_returnsFalseWithoutThrowing() {
        // WHEN
        boolean belongs = service.belongsToThisService(null);

        // THEN
        assertFalse(belongs);
        verifyNoInteractions(flowRepository);
    }

    @Test
    @DisplayName("belongsToThisService returns false for a malformed state without throwing")
    void belongsToThisService_malformedState_returnsFalseWithoutThrowing() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(false);

        // WHEN
        boolean belongs = service.belongsToThisService(STATE);

        // THEN
        assertFalse(belongs);
        verifyNoInteractions(flowRepository);
    }

    @Test
    @DisplayName("belongsToThisService returns false when no active flow has the state hash")
    void belongsToThisService_missingFlow_returnsFalse() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.empty());

        // WHEN
        boolean belongs = service.belongsToThisService(STATE);

        // THEN
        assertFalse(belongs);
        verify(flowRepository).findByStateHash(STATE_HASH);
    }

    @Test
    @DisplayName("belongsToThisService returns true when an active flow has the state hash")
    void belongsToThisService_existingFlow_returnsTrue() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(pendingFlow(null)));

        // WHEN
        boolean belongs = service.belongsToThisService(STATE);

        // THEN
        assertTrue(belongs);
        verify(flowRepository).findByStateHash(STATE_HASH);
    }

    @Test
    @DisplayName("belongsToThisService recognizes an archived legacy state without making it a success")
    void belongsToThisService_legacyArchivedState_returnsTrue() {
        // GIVEN
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.empty());
        when(flowRepository.existsLegacyStateHash(STATE_HASH)).thenReturn(true);

        // WHEN
        boolean belongs = service.belongsToThisService(STATE);

        // THEN
        assertTrue(belongs);
        verify(flowRepository).existsLegacyStateHash(STATE_HASH);
    }

    @Test
    @DisplayName("belongsToThisService leaves a consumed flow unchanged without saving it")
    void belongsToThisService_consumedFlow_returnsTrueAndLeavesItUnchanged() {
        // GIVEN
        GitInstallationFlow consumed = pendingFlow(INSTALLATION_ID);
        consumed.setConsumedAt(NOW.minusSeconds(30));
        consumed.setExpiresAt(NOW.minusSeconds(60));
        when(stateCodec.isWellFormed(STATE)).thenReturn(true);
        when(stateCodec.hash(STATE)).thenReturn(STATE_HASH);
        when(flowRepository.findByStateHash(STATE_HASH)).thenReturn(Optional.of(consumed));

        // WHEN
        boolean belongs = service.belongsToThisService(STATE);

        // THEN
        assertTrue(belongs);
        assertEquals(NOW.minusSeconds(30), consumed.getConsumedAt());
        assertEquals(INSTALLATION_ID, consumed.getVerificationInstallationId());
        verify(flowRepository).findByStateHash(STATE_HASH);
        verify(flowRepository, never()).save(any());
        verify(flowRepository, never()).consume(any(), any(), any());
        verify(flowRepository, never()).cancel(any(), any());
    }

    @Test
    @DisplayName("validateReturnPath accepts the focal organization route")
    void validateReturnPath_focalRoute_accepts() {
        // WHEN / THEN
        service.validateReturnPath("/o/tup/admin/settings");
        service.validateReturnPath(null);
        service.validateReturnPath(" ");
    }

    @Test
    @DisplayName("validateReturnPath rejects an encoded traversal before the repository is touched")
    void validateReturnPath_encodedTraversal_throwsBadRequest() {
        // WHEN / THEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.validateReturnPath("/o/tup/%2e%2e/admin/settings"));
        assertEquals(HttpStatus.BAD_REQUEST, thrown.getStatusCode());
    }
}

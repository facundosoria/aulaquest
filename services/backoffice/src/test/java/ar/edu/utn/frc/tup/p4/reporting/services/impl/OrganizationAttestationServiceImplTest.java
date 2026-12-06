package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Covers which requests attest an organization, the bounded cache, the failure backoff and the tolerance to failures. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for OrganizationAttestationServiceImpl")
class OrganizationAttestationServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-31T12:00:00Z");

    @Mock
    private OrganizationStatusRepository organizationStatusRepository;

    @Mock
    private Clock clock;

    @InjectMocks
    private OrganizationAttestationServiceImpl service;

    @BeforeEach
    void freezeClock() {
        lenient().when(clock.instant()).thenReturn(NOW);
    }

    private void advanceClockBy(Duration elapsed) {
        lenient().when(clock.instant()).thenReturn(NOW.plus(elapsed));
    }

    @Test
    @DisplayName("A person with a valid organization UUID registers that organization once")
    void attest_personWithValidUuid_registersOrganization() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();

        // WHEN
        service.attest("user", organizationId.toString());

        // THEN
        verify(organizationStatusRepository, times(1)).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("The same organization is sent to the repository only once")
    void attest_sameOrganizationTwice_registersOnlyOnce() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();

        // WHEN
        service.attest("user", organizationId.toString());
        service.attest("user", organizationId.toString());

        // THEN
        verify(organizationStatusRepository, times(1)).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Two different organizations are registered once each")
    void attest_twoOrganizations_registersEach() {
        // GIVEN
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        // WHEN
        service.attest("user", first.toString());
        service.attest("user", second.toString());

        // THEN
        verify(organizationStatusRepository, times(1)).registerIfAbsent(first);
        verify(organizationStatusRepository, times(1)).registerIfAbsent(second);
    }

    @Test
    @DisplayName("A service principal never attests an organization")
    void attest_servicePrincipal_ignores() {
        // GIVEN / WHEN
        service.attest("service", UUID.randomUUID().toString());

        // THEN
        verifyNoInteractions(organizationStatusRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("A missing or blank principal type is ignored")
    void attest_nullOrBlankPrincipal_ignores(String principalType) {
        // GIVEN / WHEN
        service.attest(principalType, UUID.randomUUID().toString());

        // THEN
        verifyNoInteractions(organizationStatusRepository);
    }

    @Test
    @DisplayName("An unknown principal type is ignored")
    void attest_unknownPrincipalType_ignores() {
        // GIVEN / WHEN
        service.attest("robot", UUID.randomUUID().toString());

        // THEN
        verifyNoInteractions(organizationStatusRepository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("A missing or blank organization header is ignored")
    void attest_nullOrBlankHeader_ignores(String organizationHeader) {
        // GIVEN / WHEN
        service.attest("user", organizationHeader);

        // THEN
        verifyNoInteractions(organizationStatusRepository);
    }

    @Test
    @DisplayName("An invalid UUID is ignored without propagating an exception")
    void attest_invalidUuid_ignoresWithoutException() {
        // GIVEN / WHEN / THEN
        assertDoesNotThrow(() -> service.attest("user", "not-a-uuid"));
        verifyNoInteractions(organizationStatusRepository);
    }

    @Test
    @DisplayName("The principal type is matched ignoring case")
    void attest_uppercasePrincipalType_registers() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();

        // WHEN
        service.attest("USER", organizationId.toString());

        // THEN
        verify(organizationStatusRepository).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Surrounding whitespace in the organization header is trimmed")
    void attest_headerWithSurroundingSpaces_registersTrimmedUuid() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();

        // WHEN
        service.attest("user", "  " + organizationId + " ");

        // THEN
        verify(organizationStatusRepository).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("A data access failure is swallowed")
    void attest_repositoryThrowsDataAccessException_swallowsIt() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        doThrow(new DataAccessResourceFailureException("database down"))
                .when(organizationStatusRepository).registerIfAbsent(organizationId);

        // WHEN / THEN
        assertDoesNotThrow(() -> service.attest("user", organizationId.toString()));
        verify(organizationStatusRepository).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Any runtime failure is swallowed, not only data access ones")
    void attest_repositoryThrowsRuntimeException_swallowsIt() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        doThrow(new IllegalStateException("unexpected"))
                .when(organizationStatusRepository).registerIfAbsent(organizationId);

        // WHEN / THEN
        assertDoesNotThrow(() -> service.attest("user", organizationId.toString()));
        verify(organizationStatusRepository).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Within the backoff after a failure the organization is not retried")
    void attest_withinFailureBackoff_doesNotRetry() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        doThrow(new DataAccessResourceFailureException("database down"))
                .when(organizationStatusRepository).registerIfAbsent(organizationId);
        service.attest("user", organizationId.toString());
        advanceClockBy(OrganizationAttestationServiceImpl.FAILURE_BACKOFF.minusSeconds(1));

        // WHEN
        service.attest("user", organizationId.toString());

        // THEN
        verify(organizationStatusRepository, times(1)).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Once the failure backoff ends the organization is retried")
    void attest_afterFailureBackoff_retries() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        doThrow(new DataAccessResourceFailureException("database down"))
                .doNothing()
                .when(organizationStatusRepository).registerIfAbsent(organizationId);
        service.attest("user", organizationId.toString());
        advanceClockBy(OrganizationAttestationServiceImpl.FAILURE_BACKOFF);

        // WHEN
        service.attest("user", organizationId.toString());
        service.attest("user", organizationId.toString());

        // THEN
        verify(organizationStatusRepository, times(2)).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Just before the cache entry expires the organization is still skipped")
    void attest_beforeCacheExpiry_skips() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        service.attest("user", organizationId.toString());
        advanceClockBy(OrganizationAttestationServiceImpl.ATTESTED_TTL.minusSeconds(1));

        // WHEN
        service.attest("user", organizationId.toString());

        // THEN
        verify(organizationStatusRepository, times(1)).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Once the cache entry expires the organization is registered again")
    void attest_afterCacheExpiry_registersAgain() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        service.attest("user", organizationId.toString());
        advanceClockBy(OrganizationAttestationServiceImpl.ATTESTED_TTL);

        // WHEN
        service.attest("user", organizationId.toString());

        // THEN
        verify(organizationStatusRepository, times(2)).registerIfAbsent(organizationId);
    }

    @Test
    @DisplayName("Reaching the cache cap empties it, so an earlier organization is registered again")
    void attest_cacheCapReached_forgetsEarlierOrganizations() {
        // GIVEN
        UUID first = UUID.randomUUID();
        service.attest("user", first.toString());
        for (int i = 1; i < OrganizationAttestationServiceImpl.MAX_TRACKED; i++) {
            service.attest("user", UUID.randomUUID().toString());
        }

        // WHEN
        service.attest("user", UUID.randomUUID().toString());
        service.attest("user", first.toString());

        // THEN
        verify(organizationStatusRepository, times(2)).registerIfAbsent(first);
    }

    @Test
    @DisplayName("Below the cache cap an earlier organization stays cached")
    void attest_belowCacheCap_keepsEarlierOrganizations() {
        // GIVEN
        UUID first = UUID.randomUUID();
        service.attest("user", first.toString());
        for (int i = 1; i < OrganizationAttestationServiceImpl.MAX_TRACKED; i++) {
            service.attest("user", UUID.randomUUID().toString());
        }

        // WHEN
        service.attest("user", first.toString());

        // THEN
        verify(organizationStatusRepository, times(1)).registerIfAbsent(first);
    }
}

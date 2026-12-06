package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceJpaRepository;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AttemptIdentityFenceServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");
    private static final UUID ORGANIZATION = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final String ATTEMPT = "attempt-1";

    private final AttemptAbortFenceJpaRepository fences = mock(AttemptAbortFenceJpaRepository.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final AuthzProperties authorization = new AuthzProperties();
    private final AttemptIdentityFenceService service;

    private MockHttpServletRequest request;

    AttemptIdentityFenceServiceTest() {
        authorization.getHeaders().setPrincipalType(IdentityHeaders.PRINCIPAL_TYPE);
        authorization.getHeaders().setOrganizationId(IdentityHeaders.ORGANIZATION_ID);
        service = new AttemptIdentityFenceService(fences, authorization, transactions,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @BeforeEach
    void setUp() {
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void aServicePrincipalWithAValidOrganizationIsTheFenceScope() {
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());

        assertThat(service.callerOrganization()).contains(ORGANIZATION);
    }

    @Test
    void aUserPrincipalIsNeverUsedAsTheFenceScope() {
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION.toString());

        assertThat(service.callerOrganization()).isEmpty();
    }

    @Test
    void aMissingOrMalformedOrganizationCannotFence() {
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");

        assertThat(service.callerOrganization()).isEmpty();

        request.addHeader(IdentityHeaders.ORGANIZATION_ID, "not-a-uuid");

        assertThat(service.callerOrganization()).isEmpty();
    }

    @Test
    void noRequestCannotFenceAnAbsentAttempt() {
        RequestContextHolder.resetRequestAttributes();

        assertThat(service.callerOrganization()).isEmpty();
    }

    @Test
    void ensureFenceCreatesTheRetainedRowWhenAbsent() {
        when(fences.findByOrganizationIdAndAttemptId(ORGANIZATION, ATTEMPT)).thenReturn(Optional.empty());
        when(fences.saveAndFlush(any(AttemptAbortFenceEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.ensureFence(ORGANIZATION, ATTEMPT, AttemptAbortFenceEntity.ABORTED);

        verify(fences).saveAndFlush(any(AttemptAbortFenceEntity.class));
    }

    @Test
    void anEnsureFenceUniquenessRaceRollsBackOnlyTheInnerTransaction() {
        when(fences.findByOrganizationIdAndAttemptId(ORGANIZATION, ATTEMPT)).thenReturn(Optional.empty());
        when(fences.saveAndFlush(any(AttemptAbortFenceEntity.class)))
                .thenThrow(new DataIntegrityViolationException("concurrent fence"));

        assertThatCode(() -> service.ensureFence(ORGANIZATION, ATTEMPT, AttemptAbortFenceEntity.ABORTED))
                .doesNotThrowAnyException();
        verify(transactions).rollback(any());
    }

    @Test
    void anAlreadyReservedFenceIsNotInsertedAgain() {
        when(fences.findByOrganizationIdAndAttemptId(ORGANIZATION, ATTEMPT))
                .thenReturn(Optional.of(fence(AttemptAbortFenceEntity.CREATING)));

        service.ensureFence(ORGANIZATION, ATTEMPT, AttemptAbortFenceEntity.ABORTED);

        verify(fences, never()).saveAndFlush(any(AttemptAbortFenceEntity.class));
    }

    @Test
    void inTransactionRunsTheCallerWork() {
        String result = service.inTransaction(() -> "done");

        assertThat(result).isEqualTo("done");
        verify(transactions).commit(any());
    }

    @Test
    void lockDelegatesToThePessimisticQuery() {
        AttemptAbortFenceEntity fence = fence(AttemptAbortFenceEntity.CREATING);
        when(fences.findByOrganizationIdAndAttemptIdForUpdate(ORGANIZATION, ATTEMPT))
                .thenReturn(Optional.of(fence));

        assertThat(service.lock(ORGANIZATION, ATTEMPT)).isSameAs(fence);
    }

    @Test
    void theFirstAbortIdentityIsImmutable() {
        AttemptAbortFenceEntity fence = fence(AttemptAbortFenceEntity.ABORTED);

        fence.recordAbort("first", "PROVIDER_TERMINAL_FAILURE", "detail", NOW);

        assertThat(fence.getAbortKey()).isEqualTo("first");
        assertThat(fence.getReason()).isEqualTo("PROVIDER_TERMINAL_FAILURE");
        assertThat(fence.getAbortedAt()).isEqualTo(NOW);
        assertThatCode(() -> fence.recordAbort("second", "PREPARATION_TIMEOUT", null, NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    private static AttemptAbortFenceEntity fence(String state) {
        return AttemptAbortFenceEntity.builder().organizationId(ORGANIZATION).attemptId(ATTEMPT).state(state)
                .createdAt(NOW).build();
    }
}

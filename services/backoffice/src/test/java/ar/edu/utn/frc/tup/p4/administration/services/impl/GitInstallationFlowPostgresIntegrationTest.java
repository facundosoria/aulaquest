package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.VerifiedGitInstallationDto;
import ar.edu.utn.frc.tup.p4.administration.entities.GitInstallationFlow;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationStatus;
import ar.edu.utn.frc.tup.p4.administration.exceptions.GitInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.GitIntegrationRepository;
import ar.edu.utn.frc.tup.p4.administration.services.GitInstallationVerifier;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessConflictException;
import ar.edu.utn.frc.tup.p4.reporting.support.ReportingPostgresTestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestConstructor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL proof of the state binding, concurrency and atomicity of the
 * verified global installation flow.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
@Tag("integration")
@DisplayName("Global Git installation verification flow on PostgreSQL")
class GitInstallationFlowPostgresIntegrationTest {

    private static final String ADMIN = "admin-1";
    private static final long INSTALLATION_ID = 12345678L;
    private static final String ORGANIZATION = "challenge-templates-dev";
    /** Tenant A of the tests. */
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Tenant B of the tests. */
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Valid relative frontend route. */
    private static final String RETURN_PATH = "/o/tup/admin/settings";

    @Container
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:16-alpine"));

    @DynamicPropertySource
    static void registerContainerProperties(DynamicPropertyRegistry registry) {
        ReportingPostgresTestProperties.register(registry, POSTGRES);
        registry.add("app.git-integration.app-slug", () -> "test-app");
    }

    private final GitInstallationFlowService flowService;
    private final GitIntegrationService integrationService;
    private final GitInstallationFlowRepository flowRepository;
    private final GitIntegrationRepository integrationRepository;
    private final InstallationStateCodec stateCodec;
    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager transactionManager;

    @MockitoBean
    private GitInstallationVerifier verifier;

    @MockitoSpyBean
    private GitIntegrationRepository integrationRepositorySpy;

    GitInstallationFlowPostgresIntegrationTest(GitInstallationFlowService flowService,
            GitIntegrationService integrationService, GitInstallationFlowRepository flowRepository,
            GitIntegrationRepository integrationRepository, InstallationStateCodec stateCodec,
            JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        this.flowService = flowService;
        this.integrationService = integrationService;
        this.flowRepository = flowRepository;
        this.integrationRepository = integrationRepository;
        this.stateCodec = stateCodec;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionManager = transactionManager;
    }

    private Long boundInstallationIdFromIndependentConnection(String stateHash) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT verification_installation_id FROM administration.git_installation_flow "
                             + "WHERE state_hash = ?")) {
            statement.setString(1, stateHash);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                long value = result.getLong(1);
                return result.wasNull() ? null : value;
            }
        }
    }

    @BeforeEach
    void clean() {
        jdbcTemplate.update("DELETE FROM administration.git_installation_flow");
        jdbcTemplate.update("DELETE FROM administration.git_integration");
    }

    private GitInstallationFlow flow(String state) {
        return flowRepository.findByStateHash(stateCodec.hash(state)).orElseThrow();
    }

    private VerifiedGitInstallationDto verified(long installationId) {
        return new VerifiedGitInstallationDto(installationId, ORGANIZATION, "Organization");
    }

    @Test
    @DisplayName("The same installation id can be claimed and completed twice without losing the state")
    void claimAndComplete_sameId_isIdempotentBeforeConsume() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();

        // WHEN
        flowService.claimVerification(state, INSTALLATION_ID);
        flowService.claimVerification(state, INSTALLATION_ID);
        flowService.requirePending(state);
        GitInstallationFlowService.Completion completion = flowService.complete(state, INSTALLATION_ID);

        // THEN
        assertEquals(ADMIN, completion.requestedBy());
        assertNotNull(flow(state).getConsumedAt());
    }

    @Test
    @DisplayName("A different installation id is rejected before any remote call")
    void claimAndComplete_differentId_isRejected() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        flowService.claimVerification(state, INSTALLATION_ID);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> flowService.claimVerification(state, INSTALLATION_ID + 1));
        assertNull(flow(state).getConsumedAt());
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId());
    }

    @Test
    @DisplayName("Two concurrent completions consume the state exactly once")
    void complete_concurrentCallbacks_onlyOneWins() throws Exception {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        flowService.claimVerification(state, INSTALLATION_ID);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Boolean> task = () -> {
            ready.countDown();
            go.await(10, TimeUnit.SECONDS);
            try {
                flowService.complete(state, INSTALLATION_ID);
                return true;
            } catch (BusinessConflictException alreadyConsumed) {
                return false;
            }
        };

        // WHEN
        try {
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            List<Boolean> outcomes = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

            // THEN
            assertEquals(1, outcomes.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, outcomes.stream().filter(outcome -> !outcome).count());
            assertNotNull(flow(state).getConsumedAt());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("A verified callback persists the canonical organization and installation id")
    void completeInstallation_verified_persistsCanonicalLink() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();

        // WHEN
        integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state);

        // THEN
        GitIntegration integration = integrationRepository.findByOrganizationId(ORGANIZATION_A)
                .orElseThrow();
        assertEquals(ORGANIZATION_A, integration.getOrganizationId());
        assertEquals(ORGANIZATION, integration.getOrganization());
        assertEquals(INSTALLATION_ID, integration.getInstallationId());
        assertEquals(GitIntegrationStatus.ACTIVE, integration.getStatus());
        assertTrue(integration.isEnabled());
        assertNotNull(flow(state).getConsumedAt());
        verify(verifier).verify(INSTALLATION_ID);
    }

    @Test
    @DisplayName("A replay after the verified callback answers conflict without changing the link")
    void completeInstallation_replay_answersConflict() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));
        assertEquals(1, integrationRepository.count());
    }

    @Test
    @DisplayName("A different id in the callback is rejected before calling the verifier")
    void completeInstallation_differentId_neverVerifies() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        flowService.claimVerification(state, INSTALLATION_ID);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID + 1), state));
        verify(verifier, never()).verify(anyLong());
        assertNull(flow(state).getConsumedAt());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("A terminal verifier failure cancels the flow and persists nothing")
    void completeInstallation_terminalFailure_cancelsFlow() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenThrow(new GitInstallationVerificationException(
                HttpStatus.UNPROCESSABLE_ENTITY, "installation_not_found_for_app",
                "No installation of this GitHub App was found for that id.", false));
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();

        // WHEN / THEN
        assertThrows(GitInstallationVerificationException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));
        assertNotNull(flow(state).getConsumedAt());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("An invalid state wins over a malformed id and leaves the pending flow untouched")
    void completeInstallation_invalidStateAndMalformedId_doesNotCancelPendingFlow() {
        // GIVEN
        String pendingState = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        String unknownState = stateCodec.generate();

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> integrationService.completeInstallation("abc", unknownState));
        GitInstallationFlow pending = flow(pendingState);
        assertNull(pending.getConsumedAt());
        assertNull(pending.getVerificationInstallationId());
        verify(verifier, never()).verify(anyLong());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("A valid state with a malformed id cancels the flow and never verifies")
    void completeInstallation_validStateAndMalformedId_cancelsFlow() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();

        // WHEN / THEN
        assertThrows(GitInstallationVerificationException.class,
                () -> integrationService.completeInstallation("abc", state));
        assertNotNull(flow(state).getConsumedAt());
        verify(verifier, never()).verify(anyLong());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("A retryable verifier failure leaves the flow pending and a retry succeeds")
    void completeInstallation_retryableFailure_keepsFlowForRetry() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID))
                .thenThrow(new GitInstallationVerificationException(HttpStatus.SERVICE_UNAVAILABLE,
                        "github_unavailable", "The installation verification service is unavailable right now.",
                        true, "5"))
                .thenReturn(verified(INSTALLATION_ID));
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();

        // WHEN
        assertThrows(GitInstallationVerificationException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));

        // THEN
        assertNull(flow(state).getConsumedAt());
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId());
        integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state);
        assertNotNull(flow(state).getConsumedAt());
        assertEquals(1, integrationRepository.count());
    }

    @Test
    @DisplayName("A persistence failure rolls back the state consume")
    void completeInstallation_persistenceFailure_rollsBackConsume() {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        doThrow(new DataIntegrityViolationException("boom")).when(integrationRepositorySpy).saveAndFlush(any());
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();

        // WHEN / THEN
        assertThrows(DataIntegrityViolationException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));
        assertNull(flow(state).getConsumedAt(), "The consume must roll back with the persistence");
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId(),
                "The binding must survive the persistence rollback");
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("Two concurrent first claims with different ids have exactly one durable winner")
    void claimVerification_concurrentDifferentIds_onlyOneWins() throws Exception {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        long otherInstallationId = INSTALLATION_ID + 1;
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Long> first = claimTask(state, INSTALLATION_ID, ready, go);
        Callable<Long> second = claimTask(state, otherInstallationId, ready, go);

        // WHEN
        try {
            Future<Long> firstOutcome = executor.submit(first);
            Future<Long> secondOutcome = executor.submit(second);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            List<Long> outcomes = Arrays.asList(firstOutcome.get(10, TimeUnit.SECONDS),
                    secondOutcome.get(10, TimeUnit.SECONDS));

            // THEN
            List<Long> winners = outcomes.stream().filter(Objects::nonNull).toList();
            assertEquals(1, winners.size());
            assertEquals(winners.get(0), flow(state).getVerificationInstallationId());
            assertNull(flow(state).getConsumedAt());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Two concurrent full callbacks persist exactly one integration")
    void completeInstallation_concurrentCallbacks_onlyOneIntegrationWrite() throws Exception {
        // GIVEN
        when(verifier.verify(INSTALLATION_ID)).thenReturn(verified(INSTALLATION_ID));
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Boolean> task = () -> {
            ready.countDown();
            go.await(10, TimeUnit.SECONDS);
            try {
                integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state);
                return true;
            } catch (BusinessConflictException alreadyConsumed) {
                return false;
            }
        };

        // WHEN
        try {
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            List<Boolean> outcomes = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

            // THEN
            assertEquals(1, outcomes.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, integrationRepository.count());
            assertNotNull(flow(state).getConsumedAt());
            verify(verifier, atLeastOnce()).verify(INSTALLATION_ID);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("The remote call has no ambient transaction and sees the committed binding")
    void completeInstallation_remoteCallHasNoTransactionAndSeesBinding() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        when(verifier.verify(INSTALLATION_ID)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(INSTALLATION_ID, boundInstallationIdFromIndependentConnection(stateCodec.hash(state)));
            throw new GitInstallationVerificationException(HttpStatus.SERVICE_UNAVAILABLE,
                    "github_unavailable", "The installation verification service is unavailable right now.",
                    true, "5");
        });

        // WHEN / THEN
        assertThrows(GitInstallationVerificationException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));
        assertNull(flow(state).getConsumedAt());
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("An ambient caller transaction is suspended for the remote call")
    void completeInstallation_ambientTransaction_isSuspendedForRemoteCall() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        when(verifier.verify(INSTALLATION_ID)).thenAnswer(invocation -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw new GitInstallationVerificationException(HttpStatus.SERVICE_UNAVAILABLE,
                    "github_unavailable", "The installation verification service is unavailable right now.",
                    true, "5");
        });
        TransactionTemplate ambient = new TransactionTemplate(transactionManager);

        // WHEN / THEN
        assertThrows(GitInstallationVerificationException.class, () -> ambient.execute(status -> {
            integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state);
            return null;
        }));
        assertNull(flow(state).getConsumedAt());
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId());
    }

    @Test
    @DisplayName("A cancel during the remote call persists nothing and keeps the binding")
    void completeInstallation_cancelDuringVerifier_persistsNothing() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        when(verifier.verify(INSTALLATION_ID)).thenAnswer(invocation -> {
            jdbcTemplate.update("UPDATE administration.git_installation_flow SET consumed_at = now() "
                    + "WHERE state_hash = ?", stateCodec.hash(state));
            return verified(INSTALLATION_ID);
        });

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));
        assertNotNull(flow(state).getConsumedAt());
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("An expiry during the remote call persists nothing and keeps the binding")
    void completeInstallation_expiryDuringVerifier_persistsNothing() {
        // GIVEN
        String state = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        when(verifier.verify(INSTALLATION_ID)).thenAnswer(invocation -> {
            jdbcTemplate.update("UPDATE administration.git_installation_flow "
                    + "SET expires_at = now() - interval '1 second' WHERE state_hash = ?", stateCodec.hash(state));
            return verified(INSTALLATION_ID);
        });

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> integrationService.completeInstallation(String.valueOf(INSTALLATION_ID), state));
        assertNull(flow(state).getConsumedAt());
        assertEquals(INSTALLATION_ID, flow(state).getVerificationInstallationId());
        assertEquals(0, integrationRepository.count());
    }

    @Test
    @DisplayName("Two organizations can have a pending flow at the same time")
    void start_twoOrganizations_haveIndependentPendingFlows() {
        // WHEN
        String stateA = flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH).state();
        String stateB = flowService.start(ORGANIZATION_B, ADMIN, RETURN_PATH).state();

        // THEN
        assertEquals(ORGANIZATION_A, flow(stateA).getOrganizationId());
        assertEquals(ORGANIZATION_B, flow(stateB).getOrganizationId());
        assertNull(flow(stateA).getConsumedAt());
        assertNull(flow(stateB).getConsumedAt());
    }

    @Test
    @DisplayName("A second pending flow of the same organization is rejected")
    void start_sameOrganizationTwice_isRejected() {
        // GIVEN
        flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH);

        // WHEN / THEN
        assertThrows(BusinessConflictException.class,
                () -> flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH));
        assertEquals(1, flowRepository.count());
    }

    @Test
    @DisplayName("A concurrent second pending flow of the same organization has exactly one winner")
    void start_concurrentSameOrganization_onlyOneWins() throws Exception {
        // GIVEN
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        Callable<Boolean> task = () -> {
            ready.countDown();
            go.await(10, TimeUnit.SECONDS);
            try {
                flowService.start(ORGANIZATION_A, ADMIN, RETURN_PATH);
                return true;
            } catch (BusinessConflictException pending) {
                return false;
            }
        };

        // WHEN
        try {
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
            List<Boolean> outcomes = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));

            // THEN
            assertEquals(1, outcomes.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, outcomes.stream().filter(outcome -> !outcome).count());
            assertEquals(1, flowRepository.count());
        } finally {
            executor.shutdownNow();
        }
    }

    private Callable<Long> claimTask(String state, long installationId, CountDownLatch ready, CountDownLatch go) {
        return () -> {
            ready.countDown();
            go.await(10, TimeUnit.SECONDS);
            try {
                flowService.claimVerification(state, installationId);
                return installationId;
            } catch (BusinessConflictException alreadyBound) {
                return null;
            }
        };
    }
}

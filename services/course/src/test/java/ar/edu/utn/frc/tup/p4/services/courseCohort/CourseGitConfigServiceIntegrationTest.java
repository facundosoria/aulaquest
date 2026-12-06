package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerifier;
import ar.edu.utn.frc.tup.p4.dtos.VerifiedGitHubAppInstallationDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlow;
import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseIntegration;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.CohortGitInstallationFlowRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseBaseRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseIntegrationRepository;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortGitInstallationFlowService.StartResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
class CourseGitConfigServiceIntegrationTest {

    private static final long INSTALLATION_ID = 12345678L;
    private static final String INSTALLATION_ID_TEXT = "12345678";
    private static final String CANONICAL_ORG = "canonical-account-login";

    @Autowired
    private CourseGitConfigService service;

    @Autowired
    private CohortGitInstallationFlowService installationFlowService;

    @MockitoSpyBean
    private CohortGitInstallationFlowRepository flowRepository;

    @MockitoSpyBean
    private CourseIntegrationRepository integrationRepository;

    @Autowired
    private CourseCohortRepository cohortRepository;

    @Autowired
    private CourseBaseRepository courseBaseRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @MockitoBean
    private GitHubAppInstallationVerifier installationVerifier;

    private CourseCohort cohort;
    private UUID actorId;

    @BeforeEach
    void setUp() {
        flowRepository.deleteAll();
        integrationRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
        Institution institution = institutionRepository.save(new Institution("UTN", true));
        CourseBase courseBase = courseBaseRepository.save(
                TestOrganization.courseBase(institution, "Programacion IV", "Descripcion"));
        cohort = cohortRepository.save(
                new CourseCohort(courseBase, LocalDate.now().plusDays(1), LocalDate.now().plusMonths(3)));
        actorId = UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {
        flowRepository.deleteAll();
        integrationRepository.deleteAll();
        cohortRepository.deleteAll();
        courseBaseRepository.deleteAll();
        institutionRepository.deleteAll();
    }

    @Test
    void createsTheActiveIntegrationFromNoConfigurationOnlyAfterVerification() {
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, CANONICAL_ORG, "Organization"));

        OrganizationScope.setRequireContext(true);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        try {
            service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install");
        } finally {
            RequestContextHolder.resetRequestAttributes();
            OrganizationScope.setRequireContext(false);
        }

        CourseIntegration integration = integrationRepository
                .findByCourseCohortIdAndProviderTypeAndActiveTrue(cohort.getId(), "GITHUB")
                .orElseThrow();
        assertThat(integration.getOrganizationName()).isEqualTo(CANONICAL_ORG);
        assertThat(integration.getInstallationId()).isEqualTo(INSTALLATION_ID_TEXT);
        assertThat(integration.getCredentialRef()).isNull();
        assertThat(integration.isActive()).isTrue();
        assertThat(integration.getCreatedUser()).isEqualTo(actorId);
        assertThat(integration.getLastUpdatedUser()).isEqualTo(actorId);
        assertThat(flowRepository.findById(started.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.CONSUMED);
        verify(installationVerifier).verify(INSTALLATION_ID, TestOrganization.ID);
    }

    @Test
    void aTerminalRejectionCancelsTheFlowAndKeepsTheValidIntegrationUntouched() {
        CourseIntegration existing = seedIntegration();
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        GitHubAppInstallationVerificationException terminal =
                new GitHubAppInstallationVerificationException(HttpStatus.NOT_FOUND,
                        "installation_not_found_for_app",
                        "No se encontro una instalacion de esta GitHub App para ese ID", false);
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID)).thenThrow(terminal);

        assertThatThrownBy(() ->
                service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install"))
                .isSameAs(terminal);

        CourseIntegration unchanged = integrationRepository.findById(existing.getId()).orElseThrow();
        assertThat(unchanged.getOrganizationName()).isEqualTo("old-org");
        assertThat(unchanged.getInstallationId()).isEqualTo("inst-old");
        assertThat(unchanged.getCredentialRef()).isEqualTo("vault:ref/old");
        assertThat(integrationRepository.count()).isEqualTo(1);
        assertThat(flowRepository.findById(started.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.CANCELLED);
        assertThat(flowRepository.findById(started.flowId()).orElseThrow().getConsumedAt()).isNull();
    }

    @Test
    void aRetryableRejectionLeavesTheFlowPendingAndAllowsADeliberateRetry() {
        CourseIntegration existing = seedIntegration();
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        GitHubAppInstallationVerificationException retryable =
                new GitHubAppInstallationVerificationException(HttpStatus.SERVICE_UNAVAILABLE,
                        "github_unavailable",
                        "GitHub no esta disponible en este momento", true);
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID)).thenThrow(retryable);

        assertThatThrownBy(() ->
                service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install"))
                .isSameAs(retryable);

        CohortGitInstallationFlow pending = flowRepository.findById(started.flowId()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(integrationRepository.findById(existing.getId()).orElseThrow().getOrganizationName())
                .isEqualTo("old-org");
        assertThat(integrationRepository.count()).isEqualTo(1);

        assertThat(pending.getVerificationInstallationId()).isEqualTo(INSTALLATION_ID);
        assertThatThrownBy(() -> service.completeInstallation(started.state(), "87654321", "install"))
                .isInstanceOf(ResponseStatusException.class);
        verify(installationVerifier, never()).verify(eq(87654321L), any());

        doReturn(new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, CANONICAL_ORG, "Organization"))
                .when(installationVerifier).verify(INSTALLATION_ID, TestOrganization.ID);

        service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install");

        CourseIntegration updated = integrationRepository.findById(existing.getId()).orElseThrow();
        assertThat(updated.getOrganizationName()).isEqualTo(CANONICAL_ORG);
        assertThat(updated.getInstallationId()).isEqualTo(INSTALLATION_ID_TEXT);
        assertThat(updated.getCredentialRef()).isEqualTo("vault:ref/old");
        assertThat(flowRepository.findById(started.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.CONSUMED);
    }

    @Test
    void aPersistenceFailureRollsBackTheConsumedStateAndKeepsTheValidIntegration() {
        CourseIntegration existing = seedIntegration();
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        doAnswer(invocation -> {
            assertThat(flowRepository.findById(started.flowId()).orElseThrow().getStatus())
                    .isEqualTo(CohortGitInstallationFlowStatus.CONSUMED);
            throw new DataIntegrityViolationException("injected persistence failure after consume");
        }).when(integrationRepository).save(any(CourseIntegration.class));
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(
                        INSTALLATION_ID, CANONICAL_ORG, "Organization"));

        assertThatThrownBy(() ->
                service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install"))
                .isInstanceOf(DataIntegrityViolationException.class);

        CohortGitInstallationFlow flow = flowRepository.findById(started.flowId()).orElseThrow();
        assertThat(flow.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(flow.getConsumedAt()).isNull();
        CourseIntegration unchanged = integrationRepository.findById(existing.getId()).orElseThrow();
        assertThat(unchanged.getOrganizationName()).isEqualTo("old-org");
        assertThat(unchanged.getInstallationId()).isEqualTo("inst-old");
        assertThat(unchanged.getCredentialRef()).isEqualTo("vault:ref/old");
        assertThat(integrationRepository.count()).isEqualTo(1);
    }

    @Test
    void aTerminalRaceAgainstASuccessfulCallbackWritesAtMostOnceAndSettlesTheFlow() throws Exception {
        long successfulId = INSTALLATION_ID;
        long terminalId = 87654321L;
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        GitHubAppInstallationVerificationException terminal =
                new GitHubAppInstallationVerificationException(HttpStatus.NOT_FOUND,
                        "installation_not_found_for_app", "Rechazo seguro", false);
        when(installationVerifier.verify(successfulId, TestOrganization.ID)).thenReturn(
                new VerifiedGitHubAppInstallationDto(successfulId, CANONICAL_ORG, "Organization"));
        when(installationVerifier.verify(terminalId, TestOrganization.ID)).thenThrow(terminal);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> successful = pool.submit(() ->
                    complete(started.state(), Long.toString(successfulId), ready, go));
            Future<String> rejected = pool.submit(() ->
                    complete(started.state(), Long.toString(terminalId), ready, go));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<String> outcomes = List.of(
                    successful.get(10, TimeUnit.SECONDS), rejected.get(10, TimeUnit.SECONDS));
            assertThat(outcomes).contains("REJECTED");
        } finally {
            pool.shutdownNow();
        }

        assertThat(integrationRepository.count()).isLessThanOrEqualTo(1);
        CohortGitInstallationFlow settled = flowRepository.findById(started.flowId()).orElseThrow();
        assertThat(settled.getStatus()).isIn(
                CohortGitInstallationFlowStatus.CONSUMED, CohortGitInstallationFlowStatus.CANCELLED);
        if (integrationRepository.count() == 1) {
            CourseIntegration integration = integrationRepository.findAll().get(0);
            assertThat(integration.getOrganizationName()).isEqualTo(CANONICAL_ORG);
            assertThat(integration.getInstallationId()).isEqualTo(INSTALLATION_ID_TEXT);
        }
        verify(installationVerifier, times(1)).verify(anyLong(), any());

        clearInvocations(installationVerifier);
        assertThatThrownBy(() ->
                service.completeInstallation(started.state(), "11111111", "install"))
                .isInstanceOf(ResponseStatusException.class);
        verify(installationVerifier, never()).verify(anyLong(), any());
        assertThat(integrationRepository.count()).isLessThanOrEqualTo(1);
    }

    private String complete(String state, String installationId,
                            CountDownLatch ready, CountDownLatch go) throws InterruptedException {
        ready.countDown();
        go.await(5, TimeUnit.SECONDS);
        try {
            service.completeInstallation(state, installationId, "install");
            return "OK";
        } catch (RuntimeException exception) {
            return "REJECTED";
        }
    }

    @Test
    void invalidStateDoesNotCallTheVerifierOrWriteAnything() {
        assertThatThrownBy(() ->
                service.completeInstallation("not-a-state", INSTALLATION_ID_TEXT, "install"))
                .isInstanceOf(ResponseStatusException.class);

        verify(installationVerifier, never()).verify(anyLong(), any());
        assertThat(integrationRepository.count()).isZero();
        assertThat(flowRepository.count()).isZero();
    }

    @Test
    void concurrentCallbacksProduceAtMostOneWrite() throws Exception {
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID))
                .thenReturn(new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, CANONICAL_ORG, "Organization"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(() -> complete(started.state(), ready, go));
            Future<String> second = pool.submit(() -> complete(started.state(), ready, go));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", "REJECTED");
        } finally {
            pool.shutdownNow();
        }

        assertThat(integrationRepository.count()).isEqualTo(1);
        CourseIntegration integration = integrationRepository.findAll().get(0);
        assertThat(integration.getOrganizationName()).isEqualTo(CANONICAL_ORG);
        assertThat(integration.getInstallationId()).isEqualTo(INSTALLATION_ID_TEXT);
        assertThat(flowRepository.findById(started.flowId()).orElseThrow().getStatus())
                .isEqualTo(CohortGitInstallationFlowStatus.CONSUMED);
    }

    private String complete(String state, CountDownLatch ready, CountDownLatch go) throws InterruptedException {
        ready.countDown();
        go.await(5, TimeUnit.SECONDS);
        try {
            service.completeInstallation(state, INSTALLATION_ID_TEXT, "install");
            return "OK";
        } catch (RuntimeException exception) {
            return "REJECTED";
        }
    }

    @Test
    void durableClaimBlocksAnotherIdWhenTerminalCancellationCannotPersist() {
        CourseIntegration existing = seedIntegration();
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        doThrow(new DataAccessResourceFailureException("injected cancellation failure"))
                .when(flowRepository).cancelIfPendingAndNotExpiredById(any(), any());
        GitHubAppInstallationVerificationException terminal =
                new GitHubAppInstallationVerificationException(HttpStatus.NOT_FOUND,
                        "installation_not_found_for_app", "Rechazo seguro", false);
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            CohortGitInstallationFlow committed = flowRepository.findById(started.flowId()).orElseThrow();
            assertThat(committed.getVerificationInstallationId())
                    .isEqualTo(INSTALLATION_ID);
            throw terminal;
        });

        assertThatThrownBy(() -> service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install"))
                .isSameAs(terminal);
        CohortGitInstallationFlow pending = flowRepository.findById(started.flowId()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(pending.getVerificationInstallationId()).isEqualTo(INSTALLATION_ID);
        assertThatThrownBy(() -> service.completeInstallation(started.state(), "87654321", "install"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(failure -> assertThat(((ResponseStatusException) failure).getStatusCode())
                        .isEqualTo(HttpStatus.BAD_REQUEST));
        verify(installationVerifier, never()).verify(eq(87654321L), any());
        assertThat(integrationRepository.findById(existing.getId()).orElseThrow().getOrganizationName())
                .isEqualTo("old-org");
        verify(integrationRepository, times(1)).save(any()); // Only the seed, never a callback write.
    }

    @Test
    void oversizedOrganizationFromMockedPortIsSafeAndDoesNotConsumeOrOverwrite() {
        CourseIntegration existing = seedIntegration();
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        when(installationVerifier.verify(INSTALLATION_ID, TestOrganization.ID)).thenReturn(
                new VerifiedGitHubAppInstallationDto(INSTALLATION_ID, " " + "x".repeat(201) + " ", "Organization"));

        assertThatThrownBy(() -> service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install"))
                .isInstanceOf(GitHubAppInstallationVerificationException.class)
                .satisfies(failure -> {
                    GitHubAppInstallationVerificationException invalid =
                            (GitHubAppInstallationVerificationException) failure;
                    assertThat(invalid.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(invalid.getCode()).isEqualTo("github_installation_response_invalid");
                    assertThat(invalid.getMessage()).doesNotContain("x".repeat(201));
                    assertThat(invalid.isRetryable()).isTrue();
                });
        CohortGitInstallationFlow pending = flowRepository.findById(started.flowId()).orElseThrow();
        assertThat(pending.getStatus()).isEqualTo(CohortGitInstallationFlowStatus.PENDING);
        assertThat(pending.getConsumedAt()).isNull();
        assertThat(integrationRepository.findById(existing.getId()).orElseThrow().getOrganizationName())
                .isEqualTo("old-org");
        verify(integrationRepository, times(1)).save(any());
    }

    @Test
    void claimDatabaseFailureNeverCallsVerifierOrWritesIntegration() {
        StartResult started = installationFlowService.start(cohort.getId(), actorId);
        doThrow(new DataAccessResourceFailureException("injected claim database failure"))
                .when(flowRepository).claimVerificationIfPending(any(), anyLong(), any());

        assertThatThrownBy(() -> service.completeInstallation(started.state(), INSTALLATION_ID_TEXT, "install"))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(installationVerifier, never()).verify(anyLong(), any());
        verify(integrationRepository, never()).save(any());
        assertThat(integrationRepository.count()).isZero();
    }

    private CourseIntegration seedIntegration() {
        LocalDateTime now = LocalDateTime.now();
        return integrationRepository.save(CourseIntegration.builder()
                .courseCohort(cohort)
                .providerType("GITHUB")
                .organizationName("old-org")
                .installationId("inst-old")
                .credentialRef("vault:ref/old")
                .active(true)
                .createdDatetime(now)
                .lastUpdatedDatetime(now)
                .createdUser(actorId)
                .lastUpdatedUser(actorId)
                .build());
    }
}

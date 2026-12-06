package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.platform.config.DevCorsConfig;
import ar.edu.utn.frc.tup.p4.platform.config.DevStubServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalContentReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseParametersProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.attempts.events.AccountingRejectionListener;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingReversalRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationSweep;
import ar.edu.utn.frc.tup.p4.attempts.service.AutoEvaluationTimeoutSweep;
import ar.edu.utn.frc.tup.p4.attempts.worker.AutoEvaluationTimeoutWorker;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.worker.AttemptExpirationWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalAttemptRecoveryWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.attempts.worker.TheoreticalAttemptRecoveryWorker;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalContentReceiptRepository;
import ar.edu.utn.frc.tup.p4.platform.stubs.CourseParametersStubController;
import ar.edu.utn.frc.tup.p4.platform.stubs.RoadmapAuthorizationStubController;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.http.MediaType;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Proves selected new business ownership with its jobs and listeners enabled in an isolated context. */
@SpringBootTest(classes = EngineTestConfiguration.class, properties = {
    "spring.jpa.hibernate.ddl-auto=validate",
    "spring.jpa.show-sql=false",
    "spring.flyway.enabled=true",
    "app.outbox.publisher-enabled=true",
    "app.correction.expiration-enabled=true",
    "app.practical-challenge.reconciliation.enabled=true",
    "app.theoretical-challenge.reconciliation.enabled=true",
    "app.practical-challenge.reconciliation.initial-delay-ms=3600000",
    "app.theoretical-challenge.reconciliation.initial-delay-ms=3600000",
    "app.practical-challenge.reconciliation.interval-ms=3600000",
    "app.theoretical-challenge.reconciliation.interval-ms=3600000",
    "app.attempts.async-provisioning.enabled=false",
    "app.attempts.async-provisioning.initial-delay-ms=100",
    "app.attempts.async-provisioning.interval-ms=100",
    "app.kafka.consumer.practical-group-id=p7-new-runtime-content-test",
    "app.kafka.consumer.accounting-group-id=p7-new-runtime-accounting-test",
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "app.client-secret=engine-ownership-test-client-secret",
    "app.correction.callback-secret=engine-ownership-test-callback-secret",
    "eureka.client.enabled=false"
})
@EmbeddedKafka(partitions = 1, topics = {"challenges.events", "accounting.events"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@AutoConfigureMockMvc
@ActiveProfiles("prod")
class EngineOwnershipTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(EngineOwnershipTest.class);

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }
    @Autowired
    private ApplicationContext context;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private ScheduledAnnotationBeanPostProcessor scheduledTasks;

    @Autowired
    private AttemptRepository attempts;

    @Autowired
    private ChallengeRepository challenges;

    @Autowired
    private ChallengeVersionRepository versions;

    @Autowired
    private PracticalContentReceiptRepository receipts;

    @Autowired
    private MockMvc http;

    @MockitoBean
    private JwksRefreshJob jwksRefreshJob;

    @MockitoBean
    private AttemptOpeningOperations openingOperations;

    @MockitoBean
    private CourseParametersProvider parameters;

    @MockitoBean
    private CourseAccessClient courseAccess;

    @BeforeEach
    void configureCourseGit() {
        when(courseAccess.hasGitOrganization(any(), any())).thenReturn(true);
    }


    @Test
    void ownsEachBusinessListenerAndScheduledWorkerOnce() {
        assertThat(context.getBeansOfType(JwksRefreshJob.class)).hasSize(1);
        assertThat(context.getBeansOfType(ChallengeEventListener.class)).hasSize(1);
        assertThat(context.getBeansOfType(AccountingRejectionListener.class)).hasSize(1);
        assertThat(context.getBeansOfType(AccountingRejectionRecorder.class)).hasSize(1);
        assertThat(context.getBeansOfType(AccountingSettlementRecorder.class)).hasSize(1);
        assertThat(context.getBeansOfType(AccountingReversalRecorder.class)).hasSize(1);
        assertThat(context.getBeansOfType(AttemptExpirationSweep.class)).hasSize(1);
        assertThat(context.getBeansOfType(AutoEvaluationTimeoutSweep.class)).hasSize(1);
        assertThat(context.getBeansOfType(AutoEvaluationTimeoutWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(AttemptExpirationWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(PracticalAttemptRecoveryWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(PracticalProvisioningWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(TheoreticalAttemptRecoveryWorker.class)).hasSize(1);
        assertThat(context.getBeansOfType(PracticalAttemptRecovery.class)).hasSize(1);
        assertThat(context.getBeansOfType(TheoreticalAttemptRecovery.class)).hasSize(1);
        assertThat(context.getBeansOfType(OutboxPublisher.class)).hasSize(1);
        assertThat(context.getBeansOfType(AttemptRepository.class)).hasSize(1);
        assertThat(context.getBeansOfType(DevCorsConfig.class)).isEmpty();
        assertThat(context.getBeansOfType(DevStubServiceTokenProvider.class)).isEmpty();
        assertThat(context.getBeansOfType(CourseParametersStubController.class)).isEmpty();
        assertThat(context.getBeansOfType(RoadmapAuthorizationStubController.class)).isEmpty();

        assertThat(listenerRegistry.getListenerContainers()).hasSize(2)
                .allSatisfy(this::assertListenerRunning);
        assertThat(listenerRegistry.getListenerContainer("practical-content")).isNotNull();
        assertThat(listenerRegistry.getListenerContainer("accounting-rejection")).isNotNull();
        // Includes the catalog announcement retry (07-H7).
        assertThat(scheduledTasks.getScheduledTasks()).hasSize(7);
    }

    @Test
    void productionProfileDoesNotLoadDevelopmentSeedData() {
        List<UUID> developmentChallengeIds = List.of(
                UUID.fromString("aaaaaaaa-0000-4000-8000-000000000001"),
                UUID.fromString("bbbbbbbb-0000-4000-8000-000000000001"),
                UUID.fromString("bbbbbbbb-0000-4000-8000-000000000002"),
                UUID.fromString("bbbbbbbb-0000-4000-8000-000000000003"),
                UUID.fromString("bbbbbbbb-0000-4000-8000-000000000004"));
        List<UUID> developmentAttemptIds = List.of(
                UUID.fromString("dddddddd-0000-4000-8000-000000000001"),
                UUID.fromString("dddddddd-0000-4000-8000-000000000002"));

        assertThat(developmentChallengeIds)
                .allSatisfy(id -> assertThat(challenges.findById(id)).isEmpty());
        assertThat(developmentAttemptIds)
                .allSatisfy(id -> assertThat(attempts.findById(id)).isEmpty());
    }

    @Test
    void selectedNewCompositionOpensAttemptOverHttpThroughOwnedServices() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        UUID reservedItemId = UUID.randomUUID();
        LocalDateTime createdAt = LocalDateTime.now().minusDays(1);
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(studentId)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(studentId).createdAt(createdAt).build());
        ChallengeVersionEntity version = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1).title("Runtime opening")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2).approvalThreshold(60)
                .llmAllowed(false).createdBy(studentId).createdAt(createdAt).build());
        receipts.saveAndFlush(new PracticalContentReceiptEntity(challengeId, UUID.randomUUID(), createdAt));
        when(parameters.current()).thenReturn(rewardParameters());
        when(parameters.forCourse(any(UUID.class), any())).thenReturn(rewardParameters());
        when(openingOperations.checkEligibility(studentId, courseId, nodeId)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new AttemptEligibility(true, null);
        });
        when(openingOperations.reserve(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new ReservationOutcome(null, List.of(new ReservedItem(reservedItemId, null)));
        });
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return null;
        }).when(openingOperations).provision(any());
        String request = "{\"course_id\":\"" + courseId + "\",\"node_id\":\"" + nodeId
                + "\",\"attempt_type\":\"NORMAL\"}";

        http.perform(post("/api/engine-challenge/challenges/{challengeId}/intentos", challengeId)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, studentId.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.challenge_version_id").value(version.getId().toString()))
                .andExpect(jsonPath("$.course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.attempt_number").value(1))
                .andExpect(jsonPath("$.status").value("STARTED"));

        AttemptEntity started = attempts.findFirstByOrganizationIdAndStudentIdAndChallengeIdAndCourseIdAndStatus(
                TestOrganizations.TEST_ORGANIZATION,
                studentId, challengeId, courseId, AttemptStatus.STARTED).orElseThrow();
        assertThat(started.getChallengeVersionId()).isEqualTo(version.getId());
        assertThat(started.getNodeId()).isEqualTo(nodeId);
        assertThat(started.getCategory()).isEqualTo(ChallengeCategory.NORMAL);
        assertThat(started.getUsedItems()).isEqualTo(reservedItemId.toString());
        assertThat(started.getRewardParametersSnapshot()).contains("xpByDifficulty");
        assertThat(started.getStartedAt()).isNotNull();
        AttemptProvisioningContext expected = new AttemptProvisioningContext(
                started.getId(), TestOrganizations.TEST_ORGANIZATION, challengeId, studentId,
                courseId, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL, false, null,
                ItemReservationPolicy.unrestricted(), TimeLimitAction.MARK_LATE, false, false,
                GradingMode.AUTOMATIC, null, null, null, AiPolicy.NONE, AttemptMode.PRACTICE);
        verify(openingOperations).checkEligibility(studentId, courseId, nodeId);
        verify(openingOperations).reserve(expected);
        verify(openingOperations).provision(expected);
    }

    @Test
    void ownedWorkerDrainsPersistedAsyncWorkWhileNewAsyncOpeningsAreDisabled() {
        UUID studentId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(challengeId).authorId(studentId)
                .type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED).currentVersion(1)
                .createdBy(studentId).createdAt(now).build());
        ChallengeVersionEntity version = versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(UUID.randomUUID()).challengeId(challengeId).versionNumber(1).title("Persisted async opening")
                .difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2).approvalThreshold(60)
                .createdBy(studentId).createdAt(now).build());
        when(openingOperations.practicalProvisioningStatus(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null,
                    true, true, true, true, "engine-ownership-session", Instant.now(), null, null, null,
                    null, null, null, null, "PENDING", "NOT_REQUIRED", null);
        });
        when(openingOperations.activatePractical(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            AttemptProvisioningContext context = invocation.getArgument(0, AttemptProvisioningContext.class);
            return new PracticalAttemptActivationResponse(
                    context.attemptId(), "ACTIVATED", invocation.getArgument(2, Instant.class), Instant.now(),
                    invocation.getArgument(3, Instant.class), true, false,
                    invocation.getArgument(1, UUID.class), invocation.getArgument(4, String.class));
        });
        UUID attemptId = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(attemptId).studentId(studentId)
                .challengeId(challengeId).challengeVersionId(version.getId()).courseId(UUID.randomUUID())
                .nodeId(UUID.randomUUID()).category(ChallengeCategory.NORMAL).attemptNumber(1).effectiveRetries(2)
                .status(AttemptStatus.PROVISIONING).countsTowardBudget(false)
                .reservationConfirmedAt(now).provisioningRequestedAt(now)
                .workspaceDeadline(Instant.now().plusSeconds(3600)).createdBy(studentId).createdAt(now).build());

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            AttemptEntity started = attempts.findById(attemptId).orElseThrow();
            assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
            assertThat(started.getCountsTowardBudget()).isTrue();
            assertThat(started.getStartedAt()).isNotNull();
        });
    }

    private CourseParameters rewardParameters() {
        return new CourseParameters(Map.of("easy", 100, "medium", 250, "hard", 500),
                Map.of("low", 10, "medium", 20, "high", 30), 15, 20, 3, Map.of("mandatory", 100, "optional", 50),
                Map.of("PAR-01", 2, "PAR-02", 1, "PAR-03", 1, "PAR-04", 1, "PAR-05", 1, "PAR-13", 1), 0L, null, null);
    }

    private void assertListenerRunning(MessageListenerContainer container) {
        assertThat(container.isRunning()).isTrue();
    }
}

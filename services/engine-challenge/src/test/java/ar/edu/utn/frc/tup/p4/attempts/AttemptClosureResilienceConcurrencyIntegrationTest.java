package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import org.springframework.test.context.bean.override.convention.TestBean;
import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptTimeoutTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.TheoreticalAttemptRecovery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceModifierRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptExperienceRowRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Pruebas de integracion transaccional y concurrencia de ciclo de vida para el cierre de intentos.
 *
 * <p>Responsabilidad arquitectonica: valida a nivel de base de datos integrada PostgreSQL con Testcontainers
 * la resolucion de condiciones de carrera entre la finalizacion autoritativa de sumisiones (ATTEMPT_FINALIZED),
 * la llegada simultanea de correcciones (CHALLENGE_CORRECTED) y el vencimiento de timers de entrega.
 *
 * <p>Garantias de resiliencia probadas:
 * <ul>
 *   <li>Idempotencia estricta ante entregas concurrentes repetidas con el mismo identificador de evento.</li>
 *   <li>Preservacion atomica del resultado academico parcial ante expiracion concurrente.</li>
 *   <li>Emision exactamente-una-vez (exactly-once) de eventos de cierre en el Transactional Outbox.</li>
 * </ul>
 *
 * <p>HU Vinculada: G09-HU40 (Robustez, Resiliencia y Consistencia en el Cierre de Intentos).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false",
    "app.marketplace.copy.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptClosureResilienceConcurrencyIntegrationTest {

    @TestBean(methodName = "ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings#disabledClient")
    CourseStreakSettingsClient streakSettingsClient;

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptClosureResilienceConcurrencyIntegrationTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("eureka.client.enabled", () -> "false");
    }

    private static final int DEFAULT_APPROVAL_THRESHOLD = 60;
    private static final int THREAD_POOL_SIZE = 4;
    private static final int AWAIT_TIMEOUT_SECONDS = 10;
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();

    @Autowired
    private AttemptFactTransitions transitions;
    @Autowired
    private AttemptCompletionService completion;
    @Autowired
    private AttemptTimeoutTransitions timeouts;
    @Autowired
    private AttemptRepository attemptRepository;
    @Autowired
    private AttemptResultRepository resultRepository;
    @Autowired
    private ChallengeRepository challengeRepository;
    @Autowired
    private ChallengeVersionRepository versionRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;
    @Autowired
    private PracticalAttemptEventReceiptRepository receiptRepository;
    @Autowired
    private AttemptExperienceRowRepository experienceRowRepository;
    @Autowired
    private AttemptExperienceModifierRepository experienceModifierRepository;

    private ExecutorService executor;

    @BeforeEach
    void setUp() {
        executor = Executors.newFixedThreadPool(THREAD_POOL_SIZE);
        outboxEventRepository.deleteAll();
        receiptRepository.deleteAll();
        resultRepository.deleteAll();
        experienceRowRepository.deleteAll();
        experienceModifierRepository.deleteAll();
        attemptRepository.deleteAll();
    }

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("Concurrencia: Reintentos simultaneos con el mismo eventId se resuelven de forma estrictamente idempotente")
    void concurrentCorrectionsWithSameEventIdAreStrictlyIdempotent() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.THEORETICAL);

        UUID attemptId = UUID.randomUUID();
        String idempotencyKey = UUID.randomUUID().toString();
        createSubmittedAttempt(attemptId, challengeId, versionId, idempotencyKey);

        UUID eventId = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("85.00"));

        CountDownLatch readyGate = new CountDownLatch(THREAD_POOL_SIZE);
        CountDownLatch startGate = new CountDownLatch(1);

        List<CompletableFuture<Void>> tasks = List.of(
                runConcurrentTask(readyGate, startGate, () -> transitions.correctAttempt(
                        eventId, attemptId, fact, ChallengeType.THEORETICAL)),
                runConcurrentTask(readyGate, startGate, () -> transitions.correctAttempt(
                        eventId, attemptId, fact, ChallengeType.THEORETICAL)),
                runConcurrentTask(readyGate, startGate, () -> transitions.correctAttempt(
                        eventId, attemptId, fact, ChallengeType.THEORETICAL)),
                runConcurrentTask(readyGate, startGate, () -> transitions.correctAttempt(
                        eventId, attemptId, fact, ChallengeType.THEORETICAL))
        );

        assertThat(readyGate.await(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        startGate.countDown();
        CompletableFuture.allOf(tasks.toArray(new CompletableFuture[0])).get(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        // Se debe registrar un unico resultado academico
        List<AttemptResultEntity> storedResults = resultRepository.findAll();
        assertThat(storedResults).hasSize(1);
        assertThat(storedResults.getFirst().getScore()).isEqualByComparingTo("85.00");
        assertThat(storedResults.getFirst().getStatus()).isEqualTo(AcademicResultStatus.PASSED);

        // Se debe registrar un unico recibo con processed=true para este eventId
        List<PracticalAttemptEventReceiptEntity> receipts = receiptRepository.findAll();
        assertThat(receipts).hasSize(1);
        assertThat(receipts.getFirst().getEventId()).isEqualTo(eventId);
        assertThat(receipts.getFirst().isProcessed()).isTrue();

        // Exactamente un evento de cierre emitido en el Transactional Outbox
        List<OutboxEventEntity> outboxEvents = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(outboxEvents).hasSize(1);
    }

    @Test
    @DisplayName("Concurrencia: Finalizacion autoritativa y correccion simultaneas terminan en estado consistente")
    void concurrentFinalizationAndCorrectionConvergeCleanly() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.THEORETICAL);

        UUID attemptId = UUID.randomUUID();
        String idempotencyKey = UUID.randomUUID().toString();
        createStartedAttempt(attemptId, challengeId, versionId, idempotencyKey);

        UUID finalizationEventId = UUID.randomUUID();
        UUID correctionEventId = UUID.randomUUID();
        Instant submittedInstant = Instant.now();
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("90.00"));

        CountDownLatch readyGate = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);

        CompletableFuture<Void> finalizationTask = runConcurrentTask(readyGate, startGate, () ->
                transitions.applyFinalization(
                        finalizationEventId, attemptId, submittedInstant, ChallengeType.THEORETICAL));

        CompletableFuture<Void> correctionTask = runConcurrentTask(readyGate, startGate, () ->
                transitions.correctAttempt(
                        correctionEventId, attemptId, fact, ChallengeType.THEORETICAL));

        assertThat(readyGate.await(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        startGate.countDown();
        CompletableFuture.allOf(finalizationTask, correctionTask).get(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        // El intento debe converger en COMPLETED
        AttemptEntity convergedAttempt = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(convergedAttempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(convergedAttempt.getSubmittedAt()).isNotNull();

        // El resultado academico debe haberse persistido de forma consistente
        List<AttemptResultEntity> results = resultRepository.findAll();
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().getScore()).isEqualByComparingTo("90.00");

        // Debe existir exactamente un evento de cierre en outbox
        List<OutboxEventEntity> outboxEvents = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(outboxEvents).hasSize(1);
    }

    @Test
    @DisplayName("Concurrencia: Correccion sobre intento cerrado por vencimiento preserva la nota parcial sin duplicar")
    void concurrentCorrectionOnExpiredAttemptPreservesPartialScoreOnce() throws Exception {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.THEORETICAL);

        UUID attemptId = UUID.randomUUID();
        String idempotencyKey = UUID.randomUUID().toString();
        createExpiredFailedAttempt(attemptId, challengeId, versionId, idempotencyKey);

        UUID correctionEventId1 = UUID.randomUUID();
        UUID correctionEventId2 = UUID.randomUUID();
        CorrectionFact fact = new CorrectionFact("COMPLETED", new BigDecimal("70.00"));

        CountDownLatch readyGate = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);

        CompletableFuture<Void> task1 = runConcurrentTask(readyGate, startGate, () ->
                transitions.correctAttempt(correctionEventId1, attemptId, fact, ChallengeType.THEORETICAL));

        CompletableFuture<Void> task2 = runConcurrentTask(readyGate, startGate, () ->
                transitions.correctAttempt(correctionEventId2, attemptId, fact, ChallengeType.THEORETICAL));

        assertThat(readyGate.await(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue();
        startGate.countDown();
        CompletableFuture.allOf(task1, task2).get(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        // El estado debe permanecer FAILED por vencimiento original
        AttemptEntity attempt = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(attempt.getStatus()).isEqualTo(AttemptStatus.FAILED);
        assertThat(attempt.getClosureReason()).isEqualTo("EXPIRED");

        // La nota parcial debe haberse registrado exactamente una vez en AttemptResultEntity
        List<AttemptResultEntity> results = resultRepository.findAll();
        assertThat(results).hasSize(1);
        assertThat(results.getFirst().getAttemptId()).isEqualTo(attemptId);
        assertThat(results.getFirst().getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(results.getFirst().getScore()).isEqualByComparingTo("70.00");
    }

    private CompletableFuture<Void> runConcurrentTask(
            CountDownLatch readyGate, CountDownLatch startGate, Runnable action) {
        return CompletableFuture.runAsync(() -> {
            readyGate.countDown();
            try {
                if (!startGate.await(AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout waiting for startGate countdown");
                }
                action.run();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Concurrent task interrupted", ex);
            }
        }, executor);
    }

    @ParameterizedTest
    @EnumSource(ChallengeType.class)
    void correctionWaitsForOnTimeFinalizationAfterAutomaticSubmission(ChallengeType type) {
        AttemptEntity attempt = expiredAttemptWithLatePenalty(type);
        UUID attemptId = attempt.getId();
        Instant actualSubmission = attempt.getExpiresAt().minusMinutes(1)
                .atZone(ZoneId.systemDefault()).toInstant();
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("70.00"));

        assertThat(timeouts.autoSubmit(attemptId)).isTrue();
        transitions.correctAttempt(UUID.randomUUID(), attemptId, correction, type);

        assertThat(resultRepository.findByAttemptId(attemptId)).isEmpty();
        assertThat(attemptRepository.findById(attemptId).orElseThrow().getFinalizationPending()).isTrue();
        assertThat(businessEvents(outboxEventRepository.findByAggregateId(attemptId))).isEmpty();

        transitions.applyFinalization(UUID.randomUUID(), attemptId, actualSubmission, type);

        assertOnTimeResult(attemptId, actualSubmission);
    }

    @Test
    void recoveryRestoresALostFinalizationBeforeApplyingTheCorrection() {
        AttemptEntity attempt = expiredAttemptWithLatePenalty(ChallengeType.THEORETICAL);
        UUID attemptId = attempt.getId();
        Instant actualSubmission = attempt.getExpiresAt().minusMinutes(1)
                .atZone(ZoneId.systemDefault()).toInstant();
        CorrectionFact correction = new CorrectionFact("COMPLETED", new BigDecimal("70.00"));
        assertThat(timeouts.autoSubmit(attemptId)).isTrue();
        transitions.correctAttempt(UUID.randomUUID(), attemptId, correction, ChallengeType.THEORETICAL);
        TheoreticalAttemptFactReader facts = mock(TheoreticalAttemptFactReader.class);
        when(facts.findSubmission(attemptId)).thenReturn(Optional.of(actualSubmission));
        when(facts.findCorrection(attemptId)).thenReturn(Optional.of(correction));

        new TheoreticalAttemptRecovery(attemptRepository, facts, transitions, 25).reconcile();

        assertOnTimeResult(attemptId, actualSubmission);
    }

    @Test
    void deferredHttpCorrectionKeepsItsRewardInputsAcrossCommittedTransactions() {
        AttemptEntity attempt = expiredAttemptWithLatePenalty(ChallengeType.PRACTICAL);
        UUID attemptId = attempt.getId();
        Instant actualSubmission = attempt.getExpiresAt().minusMinutes(1)
                .atZone(ZoneId.systemDefault()).toInstant();
        ResultadoCorreccionRequest callback = new ResultadoCorreccionRequest(
                new BigDecimal("70.00"), new BigDecimal("72.50"), attemptId.toString(),
                null, null, null, null, "high");
        assertThat(timeouts.autoSubmit(attemptId)).isTrue();

        assertThat(completion.deferIfAwaitingFinalization(attemptId, callback)).isTrue();
        assertThat(resultRepository.findByAttemptId(attemptId)).isEmpty();
        transitions.applyFinalization(UUID.randomUUID(), attemptId, actualSubmission, ChallengeType.PRACTICAL);

        assertOnTimeResult(attemptId, actualSubmission);
        AttemptEntity completed = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(completed.getCorrectionComplexity()).isEqualTo("high");
        assertThat(completed.getCorrectionAiUsageScore()).isEqualByComparingTo("72.50");
        assertThat(receiptRepository.findByAttemptIdAndProcessed(attemptId, false)).isEmpty();
    }

    private AttemptEntity expiredAttemptWithLatePenalty(ChallengeType type) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, type);
        ChallengeVersionEntity version = versionRepository.findById(versionId).orElseThrow();
        version.setLatePolicy(LatePolicy.ACCEPT_WITH_PENALTY);
        version.setLatePenaltyPercent(20);
        versionRepository.saveAndFlush(version);
        UUID attemptId = UUID.randomUUID();
        createStartedAttempt(attemptId, challengeId, versionId, attemptId.toString());
        AttemptEntity attempt = attemptRepository.findById(attemptId).orElseThrow();
        attempt.setExpiresAt(LocalDateTime.now().withNano(0).minusMinutes(1));
        return attemptRepository.saveAndFlush(attempt);
    }

    private void assertOnTimeResult(UUID attemptId, Instant actualSubmission) {
        AttemptEntity completed = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(completed.getFinalizationPending()).isFalse();
        assertThat(completed.getIsLate()).isFalse();
        assertThat(completed.getSubmittedAt())
                .isEqualTo(LocalDateTime.ofInstant(actualSubmission, ZoneId.systemDefault()));
        assertThat(resultRepository.findByAttemptId(attemptId)).get().satisfies(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("70.00");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);
        });
        assertThat(businessEvents(outboxEventRepository.findByAggregateId(attemptId))).singleElement()
                .extracting(event -> event.getEventType()).isEqualTo("CHALLENGE_COMPLETED");
    }

    private void setupChallenge(UUID challengeId, UUID versionId, ChallengeType type) {
        LocalDateTime now = LocalDateTime.now();
        UUID authorId = UUID.randomUUID();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(authorId)
                .createdBy(authorId)
                .type(type)
                .status(ChallengeStatus.PUBLISHED)
                .createdAt(now)
                .build());

        versionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Concurrency test challenge")
                .difficulty(ChallengeDifficulty.BASIC)
                .createdBy(authorId)
                .retries(0)
                .approvalThreshold(DEFAULT_APPROVAL_THRESHOLD)
                .mandatory(false)
                .createdAt(now)
                .build());
    }

    private void createStartedAttempt(UUID attemptId, UUID challengeId, UUID versionId, String idempotencyKey) {
        LocalDateTime now = LocalDateTime.now();
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .createdBy(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(0)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.STARTED)
                .startedAt(now.minusMinutes(10))
                .expiresAt(now.plusHours(1))
                .correctionIdempotencyKey(idempotencyKey)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    private void createSubmittedAttempt(UUID attemptId, UUID challengeId, UUID versionId, String idempotencyKey) {
        LocalDateTime now = LocalDateTime.now();
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .createdBy(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(0)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.SUBMITTED)
                .startedAt(now.minusMinutes(30))
                .submittedAt(now.minusMinutes(5))
                .expiresAt(now.plusHours(1))
                .correctionIdempotencyKey(idempotencyKey)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    private void createExpiredFailedAttempt(UUID attemptId, UUID challengeId, UUID versionId, String idempotencyKey) {
        LocalDateTime now = LocalDateTime.now();
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .createdBy(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(0)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.FAILED)
                .closureReason("EXPIRED")
                .startedAt(now.minusHours(3))
                .expiresAt(now.minusHours(1))
                .completedAt(now.minusHours(1))
                .correctionIdempotencyKey(idempotencyKey)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }
}

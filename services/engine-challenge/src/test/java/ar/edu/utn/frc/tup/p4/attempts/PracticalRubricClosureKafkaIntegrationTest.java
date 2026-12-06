package ar.edu.utn.frc.tup.p4.attempts;

import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleItems;
import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAiEvaluationService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptResolutionDuration;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AiEvaluationRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CountedAttempt;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.LatePolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ScoreRounding;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.CourseStreakSettingsProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * PostgreSQL and Kafka proof of the practical rubric breakdown, from the correction event to the
 * persisted closure, its rewards, the outbox payload and the result query.
 *
 * <p>Scope: the correction-to-closure pipeline. The attempt fixture is inserted directly, so this
 * test does not open an attempt through the remote course and roadmap services.
 */
@EmbeddedKafka(partitions = 1, topics = PracticalRubricClosureKafkaIntegrationTest.TOPIC,
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
@SpringBootTest(classes = {PracticalRubricClosureKafkaIntegrationTest.Persistence.class,
        PracticalRubricClosureKafkaIntegrationTest.Services.class}, properties = {
            "app.kafka.topic.practical-events=" + PracticalRubricClosureKafkaIntegrationTest.TOPIC,
            "app.kafka.consumer.practical-group-id=practical-rubric-closure-test",
            "spring.kafka.consumer.auto-offset-reset=earliest",
            "spring.jpa.show-sql=false",
            "spring.main.web-application-type=none",
            "app.outbox.publisher-enabled=false",
            "eureka.client.enabled=false"
        })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PracticalRubricClosureKafkaIntegrationTest {

    static final String TOPIC = "practical-rubric-closure";
    private static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;
    private static final String CORRECTION_ID = "corr-rubric-1";
    private static final String RUBRIC = "[{\"criterion_id\":\"functional_correctness\",\"label\":\"Funciona\","
            + "\"weight\":70.00,\"score\":90},"
            + "{\"criterion_id\":\"code_quality\",\"label\":\"Calidad\",\"weight\":30.00,\"score\":65}]";
    private static final Duration EVENT_TIMEOUT = Duration.ofSeconds(15);

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(PracticalRubricClosureKafkaIntegrationTest.class);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired JdbcTemplate jdbc;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired AttemptCriterionScoreRepository criteria;
    @MockitoSpyBean PracticalAttemptEventReceiptRepository receipts;
    // The organization check has its own tests; this proof covers the correction pipeline.
    @MockitoBean EventOrganizationGuard organizationGuard;
    @Autowired OutboxEventRepository outbox;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptQueryService query;
    @Autowired AttemptFactTransitions transitions;
    @Autowired AttemptAiEvaluationService aiEvaluations;

    @MockitoBean AttemptGradeRectification rectifications;
    @MockitoBean ChallengeLifecycle lifecycle;
    @MockitoBean ContentConfirmation content;
    @MockitoBean PracticalAttemptFactReader practicalFacts;
    @MockitoBean TheoreticalAttemptFactReader theoreticalFacts;
    @MockitoBean RoadmapChallengeWindowClient roadmapWindow;

    @BeforeEach
    void cleanStateAndWaitForAssignment() throws Exception {
        jdbc.execute("TRUNCATE attempt_criterion_score, practical_attempt_event_receipt, outbox_event, "
                + "challenge_progress, attempt_result, attempt, challenge_version, challenge CASCADE");
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
    }

    @ParameterizedTest
    @CsvSource({"FLAT, true", "FLAT, false", "MAX_PROPORTIONAL, true", "MAX_PROPORTIONAL, false"})
    void aiAndCorrectionOrderPreservesTheSameCommittedRewardAndSingleClosure(
            XpSemantics semantics, boolean aiFirst) throws Exception {
        AttemptFixture fixture = createAttempt(AttemptStatus.SUBMITTED);
        ChallengeVersionEntity version = versions.findById(fixture.versionId()).orElseThrow();
        version.setXpSemantics(semantics);
        version.setAiAdjustmentEnabled(true);
        versions.saveAndFlush(version);
        AttemptEntity attempt = attempts.findById(fixture.attemptId()).orElseThrow();
        attempt.setItemEffects(null);
        attempt.setReservedItemSnapshot(List.of());
        attempts.saveAndFlush(attempt);
        AiEvaluationRequest announcement = new AiEvaluationRequest(UUID.randomUUID(), "SCORE_DEFERRED",
                COURSE_ID, STUDENT_ID, null, null, OffsetDateTime.now(), null, null, null);
        AiEvaluationRequest terminal = new AiEvaluationRequest(UUID.randomUUID(), "SCORE_CALCULATED",
                COURSE_ID, STUDENT_ID, 75, UUID.randomUUID(), OffsetDateTime.now(), null, null, null);
        aiEvaluations.receive(fixture.attemptId(), announcement);
        if (aiFirst) {
            aiEvaluations.receive(fixture.attemptId(), terminal);
        }

        send(fixture.attemptId(), correctionEvent(UUID.randomUUID(), fixture.attemptId(), true));
        if (!aiFirst) {
            await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                    assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getAiEvaluationPending()).isTrue());
            assertThat(businessEvents(outbox.findByAggregateId(fixture.attemptId()))).isEmpty();
            aiEvaluations.receive(fixture.attemptId(), terminal);
        }
        awaitStatus(fixture.attemptId(), AttemptStatus.COMPLETED);

        // Both maxima are 100: round(100 * 83% * 1.10) = 91.
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getExperience()).isEqualTo(91);
        assertThat(query.getResult(fixture.challengeId(), fixture.attemptId(), STUDENT_ID, TestOrganizations.TEST_ORGANIZATION,
                true, false)
                .maxExperience()).isEqualTo(100);
        assertThat(aiEvaluations.receive(fixture.attemptId(), terminal))
                .isEqualTo(AttemptAiEvaluationService.Outcome.DUPLICATE);
        send(fixture.attemptId(), correctionEvent(UUID.randomUUID(), fixture.attemptId(), true));
        await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(2));
        List<OutboxEventEntity> events = businessEvents(outbox.findByAggregateId(fixture.attemptId()));
        assertThat(events).hasSize(1);
        assertThat(payloadNumber(events.getFirst().getPayload(), "$.payload.resources.xp"))
                .isEqualByComparingTo("91");
    }

    @Test
    void rubricCorrectionClosesWithWeightedGradeRewardsAndVisibleBreakdown() throws Exception {
        AttemptFixture fixture = createAttempt(AttemptStatus.SUBMITTED);
        String correction = correctionEvent(UUID.randomUUID(), fixture.attemptId(), true);

        send(fixture.attemptId(), correction);
        awaitStatus(fixture.attemptId(), AttemptStatus.COMPLETED);

        AttemptEntity completed = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(completed.getCorrectionId()).isEqualTo(CORRECTION_ID);
        // 82.50 is kept at two decimals, then HALF_UP rounds the final grade to 83.
        assertThat(completed.getExperience()).isEqualTo(99);
        assertThat(completed.getCoins()).isEqualByComparingTo("40.00");

        AttemptResultEntity result = results.findByAttemptId(fixture.attemptId()).orElseThrow();
        assertThat(result.getScore()).isEqualByComparingTo("83");
        assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.PASSED);

        assertStoredBreakdown(fixture.attemptId());
        assertClosureOutbox(fixture.attemptId());
        assertVisibleResult(fixture);

        // A same-identity replay is acknowledged without touching the stored result or breakdown.
        send(fixture.attemptId(), correction);
        // A new identity with the same content is the partition barrier after that replay: its
        // second receipt proves the replay was consumed, and the first breakdown stays stored.
        send(fixture.attemptId(), correctionEvent(UUID.randomUUID(), fixture.attemptId(), true));
        await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                assertThat(receipts.findByAttemptIdAndProcessed(fixture.attemptId(), true)).hasSize(2));

        assertThat(results.findByAttemptId(fixture.attemptId())).isPresent();
        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getExperience()).isEqualTo(99);
        assertStoredBreakdown(fixture.attemptId());
        assertClosureOutbox(fixture.attemptId());
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = {"SUBMITTED", "STARTED"})
    void unmetMinimumsKeepTheWeightedGradeAndBreakdownWithoutRewards(AttemptStatus initialStatus) throws Exception {
        AttemptFixture fixture = createAttempt(initialStatus);
        UUID eventId = UUID.randomUUID();
        String correction = correctionEvent(eventId, fixture.attemptId(), true)
                .replace("\"quality\":82.50", "\"quality\":80,\"required_minimums_met\":false");

        send(fixture.attemptId(), correction);
        if (initialStatus == AttemptStatus.STARTED) {
            await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                    assertThat(receipts.findById(eventId)).hasValueSatisfying(receipt -> {
                        assertThat(receipt.isProcessed()).isFalse();
                        assertThat(receipt.getRequiredMinimumsMet()).isFalse();
                    }));
            assertStoredBreakdown(fixture.attemptId());
            send(fixture.attemptId(), finalizationEvent(UUID.randomUUID(), fixture.attemptId()));
        }
        awaitStatus(fixture.attemptId(), AttemptStatus.COMPLETED);

        AttemptEntity completed = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(completed.getRequiredMinimumsMet()).isFalse();
        assertThat(completed.getExperience()).isZero();
        assertThat(completed.getCoins()).isEqualByComparingTo("0");
        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("83");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        assertStoredBreakdown(fixture.attemptId());
        AttemptResultResponse response = query.getResult(
                fixture.challengeId(), fixture.attemptId(), STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(response.score()).isEqualByComparingTo("83");
        assertThat(response.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(response.criteria()).hasSize(2);
        var closure = businessEvents(outbox.findByAggregateId(fixture.attemptId()));
        assertThat(closure).hasSize(1);
        assertThat((Boolean) JsonPath.read(closure.getFirst().getPayload(),
                "$.payload.result.required_minimums_met")).isFalse();
        assertThat(payloadNumber(closure.getFirst().getPayload(), "$.payload.resources.xp")).isEqualByComparingTo("0");
    }

    @Test
    void correctionWithoutRubricKeepsTheReportedQuality() throws Exception {
        AttemptFixture fixture = createAttempt(AttemptStatus.SUBMITTED);

        send(fixture.attemptId(), correctionEvent(UUID.randomUUID(), fixture.attemptId(), false));
        awaitStatus(fixture.attemptId(), AttemptStatus.COMPLETED);

        AttemptEntity completed = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(completed.getExperience()).isEqualTo(99);
        assertThat(completed.getCoins()).isEqualByComparingTo("40.00");
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getScore())
                .isEqualByComparingTo("83");
        assertThat(criteria.findByAttemptIdOrderByCriterionId(fixture.attemptId())).isEmpty();

        AttemptResultResponse response = query.getResult(
                fixture.challengeId(), fixture.attemptId(), STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(response.score()).isEqualByComparingTo("83");
        assertThat(response.criteria()).isEmpty();
    }

    @Test
    void deferredRubricCorrectionIsAppliedOnceAfterFinalization() throws Exception {
        AttemptFixture fixture = createAttempt(AttemptStatus.STARTED);
        UUID correctionEventId = UUID.randomUUID();

        send(fixture.attemptId(), correctionEvent(correctionEventId, fixture.attemptId(), true));
        await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                assertThat(receipts.findById(correctionEventId)).hasValueSatisfying(receipt ->
                        assertThat(receipt.isProcessed()).isFalse()));

        assertThat(attempts.findById(fixture.attemptId()).orElseThrow().getStatus())
                .isEqualTo(AttemptStatus.STARTED);
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertStoredBreakdown(fixture.attemptId());

        send(fixture.attemptId(), finalizationEvent(UUID.randomUUID(), fixture.attemptId()));
        awaitStatus(fixture.attemptId(), AttemptStatus.COMPLETED);

        AttemptEntity completed = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(completed.getExperience()).isEqualTo(99);
        assertThat(completed.getCoins()).isEqualByComparingTo("40.00");
        assertThat(results.findByAttemptId(fixture.attemptId()).orElseThrow().getScore())
                .isEqualByComparingTo("83");
        assertThat(receipts.findById(correctionEventId)).hasValueSatisfying(receipt ->
                assertThat(receipt.isProcessed()).isTrue());
        assertStoredBreakdown(fixture.attemptId());
        assertClosureOutbox(fixture.attemptId());
    }

    @Test
    void acceptedLateGradeClearsBreakdownFromAnEarlierDeferredCorrection() throws Exception {
        AttemptFixture fixture = createAttempt(AttemptStatus.STARTED);
        UUID deferredEventId = UUID.randomUUID();

        send(fixture.attemptId(), correctionEvent(deferredEventId, fixture.attemptId(), true));
        await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                assertThat(receipts.findById(deferredEventId)).hasValueSatisfying(receipt ->
                        assertThat(receipt.isProcessed()).isFalse()));
        assertStoredBreakdown(fixture.attemptId());

        AttemptEntity closed = attempts.findById(fixture.attemptId()).orElseThrow();
        closed.setStatus(AttemptStatus.FAILED);
        closed.setClosureReason("EXPIRED");
        closed.setCompletedAt(LocalDateTime.now().withNano(0));
        attempts.saveAndFlush(closed);

        transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("70"), "late-accepted", List.of()),
                ChallengeType.PRACTICAL);

        assertThat(results.findByAttemptId(fixture.attemptId())).hasValueSatisfying(result -> {
            assertThat(result.getScore()).isEqualByComparingTo("70");
            assertThat(result.getStatus()).isEqualTo(AcademicResultStatus.FAILED);
        });
        assertThat(criteria.findByAttemptIdOrderByCriterionId(fixture.attemptId())).isEmpty();
    }

    @Test
    void closureFailureRollsBackTheCorrectionAndItsBreakdown() {
        AttemptFixture fixture = createAttempt(AttemptStatus.SUBMITTED);
        doThrow(new IllegalStateException("receipt save failed"))
                .when(receipts).save(any());
        List<CriterionScore> rubric = List.of(
                new CriterionScore("functional_correctness", "Funciona",
                        new BigDecimal("70.00"), new BigDecimal("90")),
                new CriterionScore("code_quality", "Calidad",
                        new BigDecimal("30.00"), new BigDecimal("65")));

        assertThatThrownBy(() -> transitions.correctAttempt(UUID.randomUUID(), fixture.attemptId(),
                new CorrectionFact("COMPLETED", new BigDecimal("82.50"), CORRECTION_ID, rubric),
                ChallengeType.PRACTICAL))
                .isInstanceOf(IllegalStateException.class);

        AttemptEntity rolledBack = attempts.findById(fixture.attemptId()).orElseThrow();
        assertThat(rolledBack.getStatus()).isEqualTo(AttemptStatus.SUBMITTED);
        assertThat(rolledBack.getExperience()).isNull();
        assertThat(results.findByAttemptId(fixture.attemptId())).isEmpty();
        assertThat(criteria.findByAttemptIdOrderByCriterionId(fixture.attemptId())).isEmpty();
        assertThat(receipts.findAll()).isEmpty();
        assertThat(outbox.findAll()).isEmpty();
    }

    private void assertStoredBreakdown(UUID attemptId) {
        var stored = criteria.findByAttemptIdOrderByCriterionId(attemptId);
        assertThat(stored).hasSize(2);
        assertThat(stored.getFirst().getCriterionId()).isEqualTo("code_quality");
        assertThat(stored.getFirst().getLabel()).isEqualTo("Calidad");
        assertThat(stored.getFirst().getWeight()).isEqualByComparingTo("30.00");
        assertThat(stored.getFirst().getScore()).isEqualByComparingTo("65");
        assertThat(stored.getFirst().getContribution()).isEqualByComparingTo("19.5");
        assertThat(stored.getLast().getCriterionId()).isEqualTo("functional_correctness");
        assertThat(stored.getLast().getContribution()).isEqualByComparingTo("63");
    }

    private void assertClosureOutbox(UUID attemptId) {
        List<OutboxEventEntity> events = businessEvents(outbox.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().getEventType()).isEqualTo("CHALLENGE_COMPLETED");
        String payload = events.getFirst().getPayload();
        assertThat(payloadNumber(payload, "$.payload.result.score")).isEqualByComparingTo("83");
        assertThat(payloadNumber(payload, "$.payload.result.max_score")).isEqualByComparingTo("100");
        assertThat(payloadNumber(payload, "$.payload.resources.xp")).isEqualByComparingTo("99");
        assertThat(payloadNumber(payload, "$.payload.resources.coins")).isEqualByComparingTo("40.00");
    }

    private static BigDecimal payloadNumber(String payload, String path) {
        Number value = JsonPath.read(payload, path);
        return new BigDecimal(value.toString());
    }

    private void assertVisibleResult(AttemptFixture fixture) {
        AttemptResultResponse response = query.getResult(
                fixture.challengeId(), fixture.attemptId(), STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
        assertThat(response.score()).isEqualByComparingTo("83");
        assertThat(response.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(response.experience()).isEqualTo(99);
        assertThat(response.coins()).isEqualByComparingTo("40.00");
        assertThat(response.criteria()).extracting(AttemptCriterionResponse::criterionId)
                .containsExactly("code_quality", "functional_correctness");
        AttemptCriterionResponse first = response.criteria().getFirst();
        assertThat(first.weight()).isEqualByComparingTo("30.00");
        assertThat(first.score()).isEqualByComparingTo("65");
        assertThat(first.contribution()).isEqualByComparingTo("19.5");
        assertThat(response.criteria().getLast().contribution()).isEqualByComparingTo("63");
    }

    private AttemptFixture createAttempt(AttemptStatus status) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(AUTHOR_ID)
                .createdBy(AUTHOR_ID)
                .type(ChallengeType.PRACTICAL)
                .status(ChallengeStatus.PUBLISHED)
                .currentVersion(1)
                .createdAt(now)
                .build());
        versions.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Practical rubric closure")
                .difficulty(ChallengeDifficulty.BASIC)
                .createdBy(AUTHOR_ID)
                .retries(0)
                .approvalThreshold(60)
                .mandatory(false)
                .gradingMode(GradingMode.AUTOMATIC)
                .maxScore(100)
                .thresholdInclusive(false)
                .scoreRounding(ScoreRounding.HALF_UP)
                .countedAttempt(CountedAttempt.BEST)
                .latePolicy(LatePolicy.ACCEPT)
                .coins(40)
                .xp(100)
                .xpSemantics(XpSemantics.MAX_PROPORTIONAL)
                .qualityVariationEnabled(false)
                .aiAdjustmentEnabled(false)
                .itemsAllowed(true)
                .allowedItemEffects("BOOST_XP")
                .maxItemsPerAttempt(1)
                .resultsVisibility(ResultsVisibility.ON_CORRECTION)
                .createdAt(now)
                .build());
        boolean submitted = status == AttemptStatus.SUBMITTED;
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .createdBy(STUDENT_ID)
                .category(ChallengeCategory.NORMAL)
                .effectiveRetries(0)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(status)
                .itemEffects("BOOST_XP").reservedItemSnapshot(sampleItems("BOOST_XP"))
                .isLate(false)
                .isMandatory(false)
                .startedAt(now.minusMinutes(submitted ? 30 : 10))
                .submittedAt(submitted ? now.minusMinutes(5) : null)
                .expiresAt(now.plusHours(1))
                .finalizationPending(false)
                .correctionIdempotencyKey(UUID.randomUUID().toString())
                .createdAt(now)
                .updatedAt(now)
                .build());
        return new AttemptFixture(challengeId, versionId, attemptId);
    }

    private void awaitStatus(UUID attemptId, AttemptStatus status) {
        await().atMost(EVENT_TIMEOUT).untilAsserted(() ->
                assertThat(attempts.findById(attemptId).orElseThrow().getStatus()).isEqualTo(status));
    }

    private void send(UUID key, String message) throws Exception {
        kafkaTemplate.send(TOPIC, key.toString(), message).get(5, TimeUnit.SECONDS);
    }

    private static String correctionEvent(UUID eventId, UUID attemptId, boolean withRubric) {
        String criteriaField = withRubric ? ",\"criteria\":" + RUBRIC : "";
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"CHALLENGE_CORRECTED\","
                + "\"event_version\":1,\"organization_id\":\"" + ORGANIZATION_ID + "\","
                + "\"timestamp\":\"" + Instant.now() + "\","
                + "\"producer\":\"practical-challenge-service\",\"payload\":{"
                + "\"attempt_id\":\"" + attemptId + "\",\"quality\":82.50,\"status\":\"COMPLETED\","
                + "\"correction_id\":\"" + CORRECTION_ID + "\"" + criteriaField + "}}";
    }

    private static String finalizationEvent(UUID eventId, UUID attemptId) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"ATTEMPT_FINALIZED\","
                + "\"event_version\":1,\"organization_id\":\"" + ORGANIZATION_ID + "\","
                + "\"timestamp\":\"" + Instant.now() + "\","
                + "\"producer\":\"practical-challenge-service\",\"payload\":{"
                + "\"attempt_id\":\"" + attemptId + "\",\"submitted_at\":\"" + Instant.now().minusSeconds(60)
                + "\"}}";
    }

    private record AttemptFixture(UUID challengeId, UUID versionId, UUID attemptId) {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    static class Persistence {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import({AttemptClosureConfiguration.class, AttemptFactTransitions.class, AttemptResolutionDuration.class,
            ChallengeEventEnvelopes.class, ChallengeEventListener.class, PracticalContentConsumerConfig.class,
            AttemptQueryService.class, AttemptAcademicFrameQuery.class})
    static class Services {
        @Bean
        Clock integrationClock() {
            return Clock.systemDefaultZone();
        }

        @Bean({"integrationCourseAccess", "readCourseAccessClient"})
        CourseAccessClient integrationCourseAccess() {
            return (professorId, courseId, organizationId) -> true;
        }
        @Bean
        CourseStreakSettingsProvider streakSettingsProvider() {
            return StreakTestSettings.disabledProvider();
        }
    }
}

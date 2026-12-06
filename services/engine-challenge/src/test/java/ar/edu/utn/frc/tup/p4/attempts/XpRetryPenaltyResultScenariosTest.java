package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExperienceBreakdownStore;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOutcomeCalculator;
import ar.edu.utn.frc.tup.p4.attempts.service.FrozenRetryPenalty;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRetryPenaltyView;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.attempts.service.RewardSnapshotReader;
import ar.edu.utn.frc.tup.p4.attempts.service.XpPenaltySourceRecorder;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.domain.model.XpPenaltySettings;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** A penalized approval from opening to the attempt result wire, on PostgreSQL (D1, D9, D10). */
@SpringBootTest(classes = XpRetryPenaltyResultScenariosTest.Persistence.class,
        properties = "spring.kafka.listener.auto-startup=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class XpRetryPenaltyResultScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID OTHER_STUDENT = UUID.fromString("44444444-4444-4444-4444-444444444444");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    static final int MAXIMUM = 80;

    static final PostgresTestDatabase DATABASE =
            PostgresTestDatabase.forClass(XpRetryPenaltyResultScenariosTest.class);

    @Autowired XpPenaltySourceRecorder recorder;
    @Autowired AttemptOutcomeCalculator calculator;
    @Autowired AttemptExperienceBreakdownStore breakdowns;
    @Autowired AttemptQueryService queries;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AttemptLifeDepletionRepository depletions;
    @MockitoBean(name = "readCourseAccessClient") CourseAccessClient courseAccessClient;
    @MockitoBean RoadmapChallengeWindowClient roadmapWindow;

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private int sequence;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE attempt_experience_modifier, attempt_experience_row, attempt_xp_penalty_source, "
                + "attempt_life_depletion, attempt_liquidation_confirmation, outbox_event, attempt_result, attempt, "
                + "challenge_version, challenge CASCADE");
    }

    @Test
    void thePenalizedApprovalPublishesItsFactsArithmeticAndRuleInSnakeCase() throws Exception {
        ChallengeVersionEntity version = challenge();
        AttemptEntity failed = closed(version, AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        AttemptEntity lastLife = closed(version, AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        confirmLifeLoss(lastLife);
        AttemptEntity recovery = passedRecovery(depleted(lastLife));
        AttemptEntity passed = opened(version, penalty(true));

        AttemptEntity open = attempts.findById(passed.getId()).orElseThrow();
        JsonNode stake = read(open.getId(), STUDENT_ID).path("experience_breakdown").path("retry_penalty");
        close(passed, version);
        JsonNode block = read(passed.getId(), STUDENT_ID).path("experience_breakdown");
        JsonNode penalty = block.path("retry_penalty");

        assertThat(stake.path("applied_percent").asInt()).isEqualTo(55);
        assertThat(stake.has("base_xp")).isFalse();
        assertThat(stake.has("penalty_xp")).isFalse();
        assertThat(penalty.path("enabled").asBoolean()).isTrue();
        assertThat(penalty.path("policy").toString()).isEqualTo(
                "{\"per_retry_percent\":10,\"per_life_lost_percent\":15,\"per_recovery_percent\":20,"
                        + "\"max_percent\":70}");
        assertThat(penalty.path("base_xp").asInt()).isEqualTo(MAXIMUM);
        assertThat(penalty.path("requested_percent").asInt()).isEqualTo(2 * 10 + 15 + 20);
        assertThat(penalty.path("applied_percent").asInt()).isEqualTo(55);
        assertThat(penalty.path("capped").asBoolean()).isFalse();
        assertThat(penalty.path("penalty_xp").asInt()).isEqualTo(-44);
        assertThat(penalty.path("awarded_xp").asInt()).isEqualTo(36);
        assertThat(penalty.path("failed_attempts").findValuesAsText("attempt_id"))
                .containsExactly(failed.getId().toString(), lastLife.getId().toString());
        assertThat(penalty.path("failed_attempts").get(1).path("life_lost").asBoolean()).isTrue();
        assertThat(penalty.path("failed_attempts").get(0).path("outcome").asText()).isEqualTo("FAILED");
        assertThat(penalty.path("recoveries").get(0).path("attempt_id").asText())
                .isEqualTo(recovery.getId().toString());
        assertThat(penalty.path("recoveries").get(0).path("depleting_attempt_id").asText())
                .isEqualTo(lastLife.getId().toString());
        int modifierSum = 0;
        for (JsonNode modifier : block.path("modifiers")) {
            modifierSum += modifier.path("bonus_xp").asInt();
        }
        assertThat(modifierSum).isEqualTo(penalty.path("penalty_xp").asInt());
        assertThat(block.path("modifiers").get(0).path("occurrences").asInt()).isEqualTo(2);
        assertThat(block.path("modifiers").get(0).path("penalty_percent").asInt()).isEqualTo(20);
        assertThat(block.path("total_awarded").asInt()).isEqualTo(36);
        assertThat(attempts.findById(passed.getId()).orElseThrow().getExperience()).isEqualTo(36);
    }

    @Test
    void aDisabledPolicyIsPublishedAsDisabledAndAnotherStudentCannotReadTheBlock() throws Exception {
        ChallengeVersionEntity version = challenge();
        closed(version, AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        AttemptEntity passed = opened(version, penalty(false));
        close(passed, version);

        JsonNode penalty = read(passed.getId(), STUDENT_ID).path("experience_breakdown").path("retry_penalty");

        assertThat(penalty.toString()).isEqualTo("{\"enabled\":false}");
        assertThat(attempts.findById(passed.getId()).orElseThrow().getExperience()).isEqualTo(MAXIMUM);
        assertThatThrownBy(() -> queries.getResult(version.getChallengeId(), passed.getId(), OTHER_STUDENT,
                TestOrganizations.TEST_ORGANIZATION, true, false))
                .isInstanceOf(AttemptOwnershipException.class);
    }

    private JsonNode read(UUID attemptId, UUID caller) throws Exception {
        AttemptEntity attempt = attempts.findById(attemptId).orElseThrow();
        return mapper.readTree(mapper.writeValueAsString(queries.getResult(attempt.getChallengeId(), attemptId,
                caller, TestOrganizations.TEST_ORGANIZATION, true, false)));
    }

    private void close(AttemptEntity attempt, ChallengeVersionEntity version) {
        AttemptEntity stored = attempts.findById(attempt.getId()).orElseThrow();
        AttemptOutcomeCalculator.Outcome outcome = calculator.rewards(stored, version,
                AcademicVersions.definition(version).settings(),
                new RewardSnapshotReader(mapper).decode(stored.getRewardParametersSnapshot()),
                new AttemptOutcomeCalculator.RewardInput(new BigDecimal("100"), AcademicResultStatus.PASSED,
                        null, 50, null));
        stored.setStatus(AttemptStatus.COMPLETED);
        stored.setCompletedAt(BASE_TIME.plusHours(1));
        stored.setCoins(outcome.coins());
        stored.setExperience(outcome.experience());
        attempts.saveAndFlush(stored);
        result(stored, AcademicResultStatus.PASSED);
        breakdowns.replace(stored.getId(), outcome.experienceBreakdown());
    }

    private static String penalty(boolean enabled) throws Exception {
        AttemptRewardParametersSnapshot base = new ObjectMapper()
                .readValue(AttemptParameterFixtures.rewardSnapshot(), AttemptRewardParametersSnapshot.class);
        return new ObjectMapper().writeValueAsString(new AttemptRewardParametersSnapshot(base.xpByDifficulty(),
                base.personalizedXpByComplexity(), base.qualityVariationPercent(), base.aiBonusPenaltyPercent(),
                base.versions(), base.coinsByRequirement(), base.maxRetries(), base.configurationRevision(),
                Map.of(), enabled ? new XpPenaltySettings(true, 10, 15, 20, 70) : XpPenaltySettings.disabled()));
    }

    private ChallengeVersionEntity challenge() {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).authorId(AUTHOR_ID).type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(AUTHOR_ID).createdAt(BASE_TIME.minusDays(1)).build());
        return versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title("Penalty result")
                .difficulty(ChallengeDifficulty.MEDIUM).retries(0).approvalThreshold(60).mandatory(true)
                .xp(MAXIMUM).xpSemantics(XpSemantics.MAX_PROPORTIONAL).maxScore(100)
                .createdBy(AUTHOR_ID).createdAt(BASE_TIME.minusDays(1)).build());
    }

    private AttemptEntity closed(ChallengeVersionEntity version, AttemptStatus status, String reason,
            AcademicResultStatus verdict) {
        AttemptEntity attempt = attempt(version, ChallengeCategory.NORMAL, status, reason,
                AttemptParameterFixtures.rewardSnapshot());
        result(attempt, verdict);
        return attempt;
    }

    private AttemptEntity opened(ChallengeVersionEntity version, String snapshot) {
        AttemptEntity attempt = attempt(version, ChallengeCategory.NORMAL, AttemptStatus.STARTED, null, snapshot);
        attempt.setXpPenaltySourcesFrozen(Boolean.TRUE);
        AttemptEntity saved = attempts.saveAndFlush(attempt);
        recorder.freeze(saved);
        return saved;
    }

    private AttemptEntity attempt(ChallengeVersionEntity version, ChallengeCategory category, AttemptStatus status,
            String reason, String snapshot) {
        sequence++;
        boolean closed = status == AttemptStatus.COMPLETED || status == AttemptStatus.FAILED;
        return attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID()).studentId(STUDENT_ID).challengeId(version.getChallengeId())
                .challengeVersionId(version.getId()).courseId(COURSE_ID).category(category)
                .attemptNumber(category == ChallengeCategory.NORMAL ? sequence : null).effectiveRetries(0)
                .rewardParametersSnapshot(snapshot).status(status).closureReason(reason)
                .startedAt(BASE_TIME.plusMinutes(sequence))
                .completedAt(closed ? BASE_TIME.plusMinutes(sequence) : null)
                .createdBy(STUDENT_ID).createdAt(BASE_TIME.plusMinutes(sequence)).build());
    }

    private void result(AttemptEntity attempt, AcademicResultStatus verdict) {
        results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(attempt.getId())
                .status(verdict).score(new BigDecimal(verdict == AcademicResultStatus.PASSED ? "100" : "20"))
                .idempotencyKey(attempt.getId().toString()).createdBy(STUDENT_ID).evaluatedAt(BASE_TIME).build());
    }

    private void confirmLifeLoss(AttemptEntity attempt) {
        attempt.setLifeDebitRequested(Boolean.TRUE);
        attempts.saveAndFlush(attempt);
        UUID closureId = UUID.randomUUID();
        outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(closureId).aggregateType("Attempt").aggregateId(attempt.getId())
                .messageKey(STUDENT_ID.toString()).eventType("CHALLENGE_COMPLETED").payload("{}")
                .status(OutboxEventStatus.PUBLISHED).createdBy(STUDENT_ID).createdAt(BASE_TIME).attemptCount(0)
                .build());
        confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closureId,
                attempt.getId(), Instant.now()));
    }

    private UUID depleted(AttemptEntity failure) {
        UUID eventId = UUID.randomUUID();
        Instant at = Instant.parse("2026-10-04T15:00:00Z");
        depletions.saveAndFlush(new AttemptLifeDepletionEntity(eventId, failure.getId(),
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, at, at, false));
        return eventId;
    }

    private AttemptEntity passedRecovery(UUID depletionId) {
        ChallengeVersionEntity recoveryVersion = challenge();
        AttemptEntity recovery = attempt(recoveryVersion, ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED, null,
                AttemptParameterFixtures.rewardSnapshot());
        recovery.setDepletionId(depletionId);
        attempts.saveAndFlush(recovery);
        result(recovery, AcademicResultStatus.PASSED);
        return recovery;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    @Import({XpPenaltySourceRecorder.class, AttemptOutcomeCalculator.class, FrozenRetryPenalty.class, AttemptRewardRules.class,
            AttemptExperienceBreakdownStore.class, AttemptRetryPenaltyView.class, RewardSnapshotReader.class,
            AttemptQueryService.class, AttemptAcademicFrameQuery.class, AcademicVersions.class})
    static class Persistence {
        @Bean
        Clock penaltyClock() {
            return Clock.systemUTC();
        }

        @Bean
        AttemptExpirationProperties expirationProperties() {
            return new AttemptExpirationProperties(24, 72);
        }
    }
}

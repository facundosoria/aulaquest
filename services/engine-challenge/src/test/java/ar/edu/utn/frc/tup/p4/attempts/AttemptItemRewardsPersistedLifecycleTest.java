package ar.edu.utn.frc.tup.p4.attempts;

import org.springframework.jdbc.core.JdbcTemplate;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import org.springframework.test.context.bean.override.convention.TestBean;
import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static ar.edu.utn.frc.tup.p4.support.OutboxTestRows.businessEvents;
import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExperienceBreakdownStore;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * End-to-end integration test asserting real database persistence and outbox event emission
 * for the complete attempt lifecycle with item effects and LLM complexity (#3895, #3897).
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AttemptItemRewardsPersistedLifecycleTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptItemRewardsPersistedLifecycleTest.class);

    @Autowired
    private JdbcTemplate cleanDatabase;

    // Closure storage uses PostgreSQL-only SQL (partial unique index + ON CONFLICT), so H2 is no evidence here.
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @TestBean(methodName = "ar.edu.utn.frc.tup.p4.attempts.fixtures.StreakTestSettings#disabledClient")
    CourseStreakSettingsClient streakSettingsClient;

    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();

    @Autowired
    private AttemptOpeningTransactions openingTransactions;
    @Autowired
    private AttemptCompletionService completionService;
    @Autowired
    private AttemptExperienceBreakdownStore breakdownStore;
    @Autowired
    private AttemptRepository attemptRepository;
    @Autowired
    private ChallengeRepository challengeRepository;
    @Autowired
    private ChallengeVersionRepository versionRepository;
    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void setUp() {
        cleanDatabase.execute("TRUNCATE outbox_event, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    void closedAttemptWithItemsCalculatesPersistedRewardsAndPublishesEvent() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.PRACTICAL, ChallengeDifficulty.MEDIUM, 60, false);

        UUID itemCoins = UUID.randomUUID();
        UUID itemXp = UUID.randomUUID();
        List<ReservedItem> reservedItems = List.of(
                new ReservedItem(itemCoins, "BOOST_COINS", new BigDecimal("2.75")),
                sampleReservation(itemXp, "BOOST_XP")
        );

        UUID attemptId = UUID.randomUUID();
        createProvisioningAttempt(attemptId, challengeId, versionId, ChallengeCategory.NORMAL);

        AttemptEntity started = activateWith(
                attemptId, ChallengeType.PRACTICAL, reservedItems);
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        assertThat(started.getUsedItems()).isEqualTo(itemCoins + "," + itemXp);
        assertThat(started.getItemEffects()).isEqualTo("BOOST_COINS,BOOST_XP");

        String idempotencyKey = UUID.randomUUID().toString();
        started.setStatus(AttemptStatus.SUBMITTED);
        started.setCorrectionIdempotencyKey(idempotencyKey);
        started.setSubmittedAt(LocalDateTime.now());
        attemptRepository.saveAndFlush(started);

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("85.00"), null, idempotencyKey, OffsetDateTime.now());
        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();

        AttemptEntity persistedAttempt = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(persistedAttempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        // The purchased factor comes from the reservation, not an Engine default.
        assertThat(persistedAttempt.getCoins()).isEqualByComparingTo("137.50");
        assertThat(persistedAttempt.getReservedItemSnapshot()).containsExactly(
                new ReservedItemSnapshot(itemCoins, "BOOST_COINS", new BigDecimal("2.75")),
                new ReservedItemSnapshot(itemXp, "BOOST_XP", new BigDecimal("1.5")));
        var breakdown = breakdownStore.find(attemptId, persistedAttempt.getExperience(), persistedAttempt.getCoins())
                .orElseThrow();
        assertThat(breakdown.modifiers()).filteredOn(modifier -> ExperienceBreakdown.ITEM_COINS_BOOST.equals(modifier.type()))
                .singleElement().satisfies(modifier -> {
                    assertThat(modifier.multiplier()).isEqualByComparingTo("2.75");
                    assertThat(modifier.bonusCoins()).isEqualByComparingTo("87.50");
                    assertThat(modifier.bonusXp()).isZero();
                });
        // The XP item is capped at 249 because the effective grade is below 100%.
        assertThat(persistedAttempt.getExperience()).isEqualTo(249);

        List<OutboxEventEntity> events = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        String payload = events.getFirst().getPayload();

        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("APPROVED");
        assertThat(JsonPath.<Number>read(payload, "$.payload.resources.coins").doubleValue()).isEqualTo(137.5);
        assertThat(JsonPath.<Integer>read(payload, "$.payload.resources.xp")).isEqualTo(249);
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
        assertThat(JsonPath.<List<String>>read(payload, "$.payload.resources.active_item"))
                .containsExactly(itemCoins.toString(), itemXp.toString());
    }

    @Test
    void failedAttemptWithShieldDoesNotSubtractLifeInPersistedOutboxEvent() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.THEORETICAL, ChallengeDifficulty.BASIC, 60, false);

        UUID shieldItem = UUID.randomUUID();
        List<ReservedItem> reservedItems = List.of(
                sampleReservation(shieldItem, "ABSORB_FAILURE")
        );

        UUID attemptId = UUID.randomUUID();
        createProvisioningAttempt(attemptId, challengeId, versionId, ChallengeCategory.NORMAL);

        AttemptEntity started = openingTransactions.activate(
                attemptId, ChallengeType.THEORETICAL, reservedItems, "hold-shield");

        String idempotencyKey = UUID.randomUUID().toString();
        started.setStatus(AttemptStatus.SUBMITTED);
        started.setCorrectionIdempotencyKey(idempotencyKey);
        started.setSubmittedAt(LocalDateTime.now());
        attemptRepository.saveAndFlush(started);

        // Score 40 is below threshold 60 -> FAILED
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("40.00"), null, idempotencyKey, OffsetDateTime.now());
        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();

        AttemptEntity persistedAttempt = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(persistedAttempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        assertThat(persistedAttempt.getCoins()).isEqualByComparingTo("0.00");
        assertThat(persistedAttempt.getExperience()).isZero();

        List<OutboxEventEntity> events = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        String payload = events.getFirst().getPayload();

        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("DISAPPROVE");
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
    }

    @Test
    void failedAttemptWithoutShieldSubtractsLifeInPersistedOutboxEvent() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.THEORETICAL, ChallengeDifficulty.BASIC, 60, false);

        UUID xpItem = UUID.randomUUID();
        List<ReservedItem> reservedItems = List.of(
                sampleReservation(xpItem, "BOOST_XP")
        );

        UUID attemptId = UUID.randomUUID();
        createProvisioningAttempt(attemptId, challengeId, versionId, ChallengeCategory.NORMAL);

        AttemptEntity started = openingTransactions.activate(
                attemptId, ChallengeType.THEORETICAL, reservedItems, "hold-unshielded");

        String idempotencyKey = UUID.randomUUID().toString();
        started.setStatus(AttemptStatus.SUBMITTED);
        started.setCorrectionIdempotencyKey(idempotencyKey);
        started.setSubmittedAt(LocalDateTime.now());
        attemptRepository.saveAndFlush(started);

        // Score 40 is below threshold 60 -> FAILED
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("40.00"), null, idempotencyKey, OffsetDateTime.now());
        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();

        List<OutboxEventEntity> events = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        String payload = events.getFirst().getPayload();

        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("DISAPPROVE");
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isTrue();
    }

    @Test
    void anExamAttemptWithAHoldDoesNotSubtractALifeInTheOutboxEvent() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.THEORETICAL, ChallengeDifficulty.BASIC, 60, false);

        UUID attemptId = UUID.randomUUID();
        createProvisioningAttempt(attemptId, challengeId, versionId, ChallengeCategory.NORMAL);
        AttemptEntity provisioning = attemptRepository.findById(attemptId).orElseThrow();
        provisioning.setExam(true);
        attemptRepository.saveAndFlush(provisioning);

        // A hold can survive a pre-deploy opening or a reservation that ignored the flag: the
        // closure must not charge the life of an exam because of it.
        AttemptEntity started = openingTransactions.activate(
                attemptId, ChallengeType.THEORETICAL, List.<ReservedItem>of(), "hold-exam");

        String idempotencyKey = UUID.randomUUID().toString();
        started.setStatus(AttemptStatus.SUBMITTED);
        started.setCorrectionIdempotencyKey(idempotencyKey);
        started.setSubmittedAt(LocalDateTime.now());
        attemptRepository.saveAndFlush(started);

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("40.00"), null, idempotencyKey, OffsetDateTime.now());
        assertThat(completionService.process(attemptId, request)).isTrue();

        List<OutboxEventEntity> events = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        String payload = events.getFirst().getPayload();

        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("DISAPPROVE");
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
    }

    @Test
    void llmChallengeWithHighComplexityAndItemBonusCalculatesCombinedExperienceInDatabaseAndOutbox() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallenge(challengeId, versionId, ChallengeType.PRACTICAL, ChallengeDifficulty.BASIC, 60, false);

        UUID bonusXpItem = UUID.randomUUID();
        List<ReservedItem> reservedItems = List.of(
                sampleReservation(bonusXpItem, "BOOST_XP")
        );

        UUID attemptId = UUID.randomUUID();
        createProvisioningAttempt(attemptId, challengeId, versionId, ChallengeCategory.LLM);

        AttemptEntity started = activateWith(
                attemptId, ChallengeType.PRACTICAL, reservedItems);

        String idempotencyKey = UUID.randomUUID().toString();
        started.setStatus(AttemptStatus.SUBMITTED);
        started.setCorrectionIdempotencyKey(idempotencyKey);
        started.setSubmittedAt(LocalDateTime.now());
        attemptRepository.saveAndFlush(started);

        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal("80.00"), null, idempotencyKey, OffsetDateTime.now(),
                null, null, null, "high");
        boolean applied = completionService.process(attemptId, request);

        assertThat(applied).isTrue();

        AttemptEntity persistedAttempt = attemptRepository.findById(attemptId).orElseThrow();
        assertThat(persistedAttempt.getStatus()).isEqualTo(AttemptStatus.COMPLETED);
        // The XP item cannot reach the 30 complexity maximum without a perfect grade.
        assertThat(persistedAttempt.getExperience()).isEqualTo(29);
        // LLM grants XP only, never coins
        assertThat(persistedAttempt.getCoins()).isEqualByComparingTo("0.00");

        List<OutboxEventEntity> events = businessEvents(outboxEventRepository.findByAggregateId(attemptId));
        assertThat(events).hasSize(1);
        String payload = events.getFirst().getPayload();

        assertThat(JsonPath.<Integer>read(payload, "$.payload.resources.xp")).isEqualTo(29);
        assertThat(JsonPath.<Double>read(payload, "$.payload.resources.coins")).isZero();
    }

    @Test
    void openingKeepsTheAuthoredShieldAliasInThePersistedVersionPolicy() {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        setupChallengeWithShieldPolicy(challengeId, versionId);

        UUID attemptId = UUID.randomUUID();
        createProvisioningAttempt(attemptId, challengeId, versionId, ChallengeCategory.NORMAL);
        AttemptEntity attempt = attemptRepository.findById(attemptId).orElseThrow();

        // The policy read at opening still carries the authored alias, untranslated.
        assertThat(openingTransactions.itemReservationPolicy(attempt))
                .isEqualTo(new ItemReservationPolicy(true, List.of("SHIELD"), 1));

        // Translation happens only on the outbound request; persisted authoring state is untouched.
        ChallengeVersionEntity persisted = versionRepository.findById(versionId).orElseThrow();
        assertThat(persisted.getAllowedItemEffects()).isEqualTo("SHIELD");
    }

    private void setupChallengeWithShieldPolicy(UUID challengeId, UUID versionId) {
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(UUID.randomUUID()).currentVersion(1).createdBy(UUID.randomUUID())
                .type(ChallengeType.THEORETICAL)
                .status(ChallengeStatus.PUBLISHED)
                .createdAt(now)
                .build());

        versionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Closure fixture").retries(2).createdBy(UUID.randomUUID())
                .difficulty(ChallengeDifficulty.BASIC)
                .approvalThreshold(60)
                .itemsAllowed(true)
                .allowedItemEffects("SHIELD")
                .maxItemsPerAttempt(1)
                .createdAt(now)
                .build());
    }

    private void setupChallenge(UUID challengeId, UUID versionId, ChallengeType type,
            ChallengeDifficulty difficulty, int approvalThreshold, boolean mandatory) {
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId)
                .authorId(UUID.randomUUID()).currentVersion(1).createdBy(UUID.randomUUID())
                .type(type)
                .status(ChallengeStatus.PUBLISHED)
                .createdAt(now)
                .build());

        versionRepository.saveAndFlush(ChallengeVersionEntity.builder()
                .id(versionId)
                .challengeId(challengeId)
                .versionNumber(1)
                .title("Closure fixture").retries(2).createdBy(UUID.randomUUID())
                .difficulty(difficulty)
                .approvalThreshold(approvalThreshold)
                .mandatory(mandatory)
                .createdAt(now)
                .build());
    }

    private void createProvisioningAttempt(UUID attemptId, UUID challengeId, UUID versionId, ChallengeCategory category) {
        LocalDateTime now = LocalDateTime.now();
        attemptRepository.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(attemptId)
                .challengeId(challengeId)
                .challengeVersionId(versionId)
                .attemptNumber(1).createdBy(STUDENT_ID)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .category(category)
                .effectiveRetries(0)
                .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                .status(AttemptStatus.PROVISIONING)
                .createdAt(now)
                .updatedAt(now)
                .build());
    }

    private AttemptEntity activateWith(UUID attemptId, ChallengeType type, List<ReservedItem> reservedItems) {
        return openingTransactions.activate(attemptId, type, reservedItems, null);
    }
}

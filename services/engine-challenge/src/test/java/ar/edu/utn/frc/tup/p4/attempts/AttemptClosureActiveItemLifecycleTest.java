package ar.edu.utn.frc.tup.p4.attempts;

import org.springframework.jdbc.core.JdbcTemplate;
import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseStreakSettingsClient;
import org.springframework.test.context.bean.override.convention.TestBean;
import static ar.edu.utn.frc.tup.p4.attempts.fixtures.ReservedItemFixtures.sampleReservation;
import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExceptionalClosure;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptOpeningTransactions;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Accounting spends only the item instances listed in {@code resources.active_item} of the closure
 * event; any reserved instance missing from that list goes back to the backpack unspent (issue #454).
 * These scenarios open real attempts with reserved items, close them through every closure path and
 * read the event persisted in the outbox, so the list Accounting receives is checked end to end.
 */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("Closure event active_item (issue #454)")
class AttemptClosureActiveItemLifecycleTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(AttemptClosureActiveItemLifecycleTest.class);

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
    private static final String ACTIVE_ITEM = "$.payload.resources.active_item";
    private static final String APPROVED_SCORE = "85.00";
    private static final String FAILED_SCORE = "40.00";

    @Autowired
    private AttemptOpeningTransactions openingTransactions;
    @Autowired
    private AttemptCompletionService completionService;
    @Autowired
    private AttemptExceptionalClosure exceptionalClosure;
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

    // ---------------------------------------------------------------- completed attempts

    @ParameterizedTest(name = "{0} item, score {1} -> {2}")
    @CsvSource({
        "BOOST_COINS, 85.00, APPROVED",
        "BOOST_COINS, 40.00, DISAPPROVE",
        "BOOST_XP, 85.00, APPROVED",
        "BOOST_XP, 40.00, DISAPPROVE",
        "ABSORB_FAILURE, 85.00, APPROVED",
        "ABSORB_FAILURE, 40.00, DISAPPROVE"
    })
    @DisplayName("every effect is reported as used, whatever the verdict")
    void everyEffectIsReportedWhateverTheVerdict(String effect, String score, String status) {
        UUID item = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, score, sampleReservation(item, effect));

        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo(status);
        assertThat(activeItems(payload)).containsExactly(item.toString());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ChallengeType.class, names = {"THEORETICAL", "PRACTICAL"})
    @DisplayName("a coin potion in an approved attempt is listed for both content types")
    void aCoinPotionIsListedForBothContentTypes(ChallengeType type) {
        UUID potion = UUID.randomUUID();

        String payload = completeWithItems(type, APPROVED_SCORE, sampleReservation(potion, "BOOST_COINS"));

        assertThat(activeItems(payload)).containsExactly(potion.toString());
    }

    @Test
    @DisplayName("an approved attempt lists the three reserved items in reservation order")
    void approvedAttemptListsEveryItemInOrder() {
        UUID shield = UUID.randomUUID();
        UUID coins = UUID.randomUUID();
        UUID xp = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE,
                sampleReservation(shield, "ABSORB_FAILURE"),
                sampleReservation(coins, "BOOST_COINS"),
                sampleReservation(xp, "BOOST_XP"));

        assertThat(activeItems(payload)).containsExactly(shield.toString(), coins.toString(), xp.toString());
    }

    @Test
    @DisplayName("a failed attempt still lists the potions, not only the shield")
    void failedAttemptListsThePotionsToo() {
        UUID shield = UUID.randomUUID();
        UUID coins = UUID.randomUUID();
        UUID xp = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, FAILED_SCORE,
                sampleReservation(shield, "ABSORB_FAILURE"),
                sampleReservation(coins, "BOOST_COINS"),
                sampleReservation(xp, "BOOST_XP"));

        assertThat(JsonPath.<String>read(payload, "$.payload.result.status")).isEqualTo("DISAPPROVE");
        assertThat(activeItems(payload)).containsExactlyInAnyOrder(
                shield.toString(), coins.toString(), xp.toString());
    }

    @Test
    @DisplayName("an attempt opened without items sends an empty list, never a missing field")
    void attemptWithoutItemsSendsAnEmptyList() {
        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE);

        Object raw = JsonPath.read(payload, ACTIVE_ITEM);
        assertThat(raw).isInstanceOf(List.class);
        assertThat(activeItems(payload)).isEmpty();
    }

    @Test
    @DisplayName("an instance reported twice by Accounting is listed once, so it is spent once")
    void duplicatedInstanceIsListedOnce() {
        UUID item = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE,
                sampleReservation(item, "BOOST_COINS"),
                sampleReservation(item, "BOOST_COINS"));

        assertThat(activeItems(payload)).containsExactly(item.toString());
    }

    @Test
    @DisplayName("a reserved item without instance id is skipped and the valid ones are kept")
    void itemWithoutInstanceIsSkipped() {
        UUID item = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE,
                sampleReservation(null, "BOOST_XP"),
                sampleReservation(item, "BOOST_COINS"));

        assertThat(activeItems(payload)).containsExactly(item.toString());
    }

    @ParameterizedTest(name = "effect \"{0}\"")
    @ValueSource(strings = {"MYSTERY_EFFECT", "boost_coins", " BOOST_XP "})
    @DisplayName("an effect the engine does not apply is still listed: Accounting decides the spend")
    void unknownOrOddlyWrittenEffectIsStillListed(String effect) {
        UUID item = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE, sampleReservation(item, effect));

        assertThat(activeItems(payload)).containsExactly(item.toString());
    }

    @Test
    @DisplayName("an item reserved without effect is still listed as used")
    void itemWithoutEffectIsStillListed() {
        UUID item = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE, sampleReservation(item, null));

        assertThat(activeItems(payload)).containsExactly(item.toString());
    }

    @Test
    @DisplayName("the event lists exactly what the attempt row stores in used_items")
    void eventMatchesTheStoredUsedItems() {
        UUID coins = UUID.randomUUID();
        UUID xp = UUID.randomUUID();

        UUID attemptId = startWithItems(ChallengeType.THEORETICAL,
                sampleReservation(coins, "BOOST_COINS"), sampleReservation(xp, "BOOST_XP"));
        String payload = complete(attemptId, APPROVED_SCORE);

        String stored = attemptRepository.findById(attemptId).orElseThrow().getUsedItems();
        assertThat(activeItems(payload)).containsExactlyElementsOf(Arrays.asList(stored.split(",")));
    }

    @Test
    @DisplayName("an older row stored as a JSON array still reaches Accounting as instance ids")
    void legacyJsonArrayRowIsStillListed() {
        UUID coins = UUID.randomUUID();
        UUID xp = UUID.randomUUID();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL);
        AttemptEntity started = attemptRepository.findById(attemptId).orElseThrow();
        started.setUsedItems("[\"" + coins + "\",\"" + xp + "\"]");
        attemptRepository.saveAndFlush(started);

        String payload = complete(attemptId, APPROVED_SCORE);

        assertThat(activeItems(payload)).containsExactly(coins.toString(), xp.toString());
    }

    @Test
    @DisplayName("a corrupted entry in used_items is never sent, the valid instances are")
    void corruptedEntryIsNeverSent() {
        UUID coins = UUID.randomUUID();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL);
        AttemptEntity started = attemptRepository.findById(attemptId).orElseThrow();
        started.setUsedItems("not-an-id," + coins);
        attemptRepository.saveAndFlush(started);

        String payload = complete(attemptId, APPROVED_SCORE);

        assertThat(activeItems(payload)).containsExactly(coins.toString());
    }

    @Test
    @DisplayName("a repeated correction callback publishes one event, so items are spent once")
    void repeatedCallbackPublishesOneEvent() {
        UUID item = UUID.randomUUID();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL, sampleReservation(item, "BOOST_COINS"));
        String key = submit(attemptId);
        ResultadoCorreccionRequest request = new ResultadoCorreccionRequest(
                new BigDecimal(APPROVED_SCORE), null, key, OffsetDateTime.now());

        assertThat(completionService.process(attemptId, request)).isTrue();
        completionService.process(attemptId, request);

        List<OutboxEventEntity> events = closureEvents(attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED);
        assertThat(events).hasSize(1);
        assertThat(activeItems(events.getFirst().getPayload())).containsExactly(item.toString());
    }

    @Test
    @DisplayName("two attempts of the same student never mix their items")
    void attemptsNeverMixTheirItems() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        String firstPayload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE,
                sampleReservation(first, "BOOST_COINS"));
        String secondPayload = completeWithItems(ChallengeType.THEORETICAL, FAILED_SCORE,
                sampleReservation(second, "BOOST_XP"));

        assertThat(activeItems(firstPayload)).containsExactly(first.toString());
        assertThat(activeItems(secondPayload)).containsExactly(second.toString());
    }

    // ---------------------------------------------------------------- combined paths

    /** Item sets a student can enter with: none, one of each family, and all of them. */
    private enum Loadout {
        NONE(),
        SHIELD("ABSORB_FAILURE"),
        COINS("BOOST_COINS"),
        XP("BOOST_XP"),
        SHIELD_AND_COINS("ABSORB_FAILURE", "BOOST_COINS"),
        ALL("ABSORB_FAILURE", "BOOST_COINS", "BOOST_XP");

        private final String[] effects;

        Loadout(String... effects) {
            this.effects = effects;
        }

        ReservedItem[] reserve() {
            return Arrays.stream(effects)
                    .map(effect -> sampleReservation(UUID.randomUUID(), effect))
                    .toArray(ReservedItem[]::new);
        }
    }

    static Stream<Arguments> completedPaths() {
        Stream.Builder<Arguments> paths = Stream.builder();
        for (ChallengeType type : List.of(ChallengeType.THEORETICAL, ChallengeType.PRACTICAL)) {
            for (String score : List.of(APPROVED_SCORE, FAILED_SCORE, "100.00", "0.00")) {
                for (Loadout loadout : Loadout.values()) {
                    paths.add(Arguments.of(type, score, loadout));
                }
            }
        }
        return paths.build();
    }

    @ParameterizedTest(name = "{0}, score {1}, items {2}")
    @MethodSource("completedPaths")
    @DisplayName("content type x score x loadout: active_item is always exactly the reserved instances")
    void everyCompletedPathListsExactlyTheReservedInstances(ChallengeType type, String score, Loadout loadout) {
        ReservedItem[] items = loadout.reserve();

        String payload = completeWithItems(type, score, items);

        assertThat(activeItems(payload)).containsExactlyElementsOf(instanceIds(items));
    }

    @ParameterizedTest(name = "items {0}")
    @EnumSource(Loadout.class)
    @DisplayName("cancellation with any loadout releases exactly the reserved instances")
    void cancellationWithAnyLoadout(Loadout loadout) {
        ReservedItem[] items = loadout.reserve();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL, items);

        exceptionalClosure.closeAsCancelled(attemptId, "teacher cancelled", null);

        assertThat(activeItems(onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED)))
                .containsExactlyElementsOf(instanceIds(items));
    }

    @ParameterizedTest(name = "{0}, items {1}")
    @MethodSource("expiredPaths")
    @DisplayName("expiration with any loadout and content type reports exactly the reserved instances")
    void expirationWithAnyLoadout(ChallengeType type, Loadout loadout) {
        ReservedItem[] items = loadout.reserve();
        UUID attemptId = startWithItems(type, items);
        AttemptEntity started = attemptRepository.findById(attemptId).orElseThrow();
        started.setExpiresAt(LocalDateTime.now().minusSeconds(5));
        attemptRepository.saveAndFlush(started);

        assertThat(exceptionalClosure.closeActiveAsExpired(attemptId)).isTrue();

        assertThat(activeItems(onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED)))
                .containsExactlyElementsOf(instanceIds(items));
    }

    static Stream<Arguments> expiredPaths() {
        return Stream.of(ChallengeType.THEORETICAL, ChallengeType.PRACTICAL)
                .flatMap(type -> Arrays.stream(Loadout.values()).map(loadout -> Arguments.of(type, loadout)));
    }

    @ParameterizedTest(name = "{0} items")
    @ValueSource(ints = {1, 2, 4, 6})
    @DisplayName("many reserved instances keep their order in the event")
    void manyInstancesKeepTheirOrder(int count) {
        ReservedItem[] items = new ReservedItem[count];
        String[] effects = {"BOOST_COINS", "BOOST_XP", "ABSORB_FAILURE"};
        for (int i = 0; i < count; i++) {
            items[i] = sampleReservation(UUID.randomUUID(), effects[i % effects.length]);
        }

        String payload = completeWithItems(ChallengeType.THEORETICAL, APPROVED_SCORE, items);

        assertThat(activeItems(payload)).containsExactlyElementsOf(instanceIds(items));
    }

    @Test
    @DisplayName("duplicates and missing ids together: each valid instance appears once, in order")
    void duplicatesAndMissingIdsTogether() {
        UUID coins = UUID.randomUUID();
        UUID xp = UUID.randomUUID();

        String payload = completeWithItems(ChallengeType.PRACTICAL, FAILED_SCORE,
                sampleReservation(coins, "BOOST_COINS"),
                sampleReservation(null, "ABSORB_FAILURE"),
                sampleReservation(xp, "BOOST_XP"),
                sampleReservation(coins, "BOOST_COINS"));

        assertThat(activeItems(payload)).containsExactly(coins.toString(), xp.toString());
    }

    @Test
    @DisplayName("a failed attempt with a shield and a life at stake lists the shield and keeps the life")
    void failedWithShieldAndLifeAtStake() {
        UUID shield = UUID.randomUUID();
        UUID coins = UUID.randomUUID();
        UUID attemptId = provisioning(ChallengeType.THEORETICAL, ChallengeCategory.NORMAL);
        openingTransactions.activate(attemptId, ChallengeType.THEORETICAL, List.of(
                sampleReservation(shield, "ABSORB_FAILURE"), sampleReservation(coins, "BOOST_COINS")), "hold-life");

        String payload = complete(attemptId, FAILED_SCORE);

        assertThat(activeItems(payload)).containsExactly(shield.toString(), coins.toString());
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
    }

    @Test
    @DisplayName("a failed attempt without a shield and a life at stake lists the potion and charges the life")
    void failedWithoutShieldChargesTheLife() {
        UUID coins = UUID.randomUUID();
        UUID attemptId = provisioning(ChallengeType.THEORETICAL, ChallengeCategory.NORMAL);
        openingTransactions.activate(attemptId, ChallengeType.THEORETICAL,
                List.of(sampleReservation(coins, "BOOST_COINS")), "hold-life");

        String payload = complete(attemptId, FAILED_SCORE);

        assertThat(activeItems(payload)).containsExactly(coins.toString());
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isTrue();
    }

    @Test
    @DisplayName("an LLM attempt with an XP potion lists the potion")
    void llmAttemptListsThePotion() {
        UUID xp = UUID.randomUUID();
        UUID attemptId = provisioning(ChallengeType.PRACTICAL, ChallengeCategory.LLM);
        openingTransactions.activate(attemptId, ChallengeType.PRACTICAL,
                List.of(sampleReservation(xp, "BOOST_XP")), null);

        String payload = complete(attemptId, APPROVED_SCORE);

        assertThat(activeItems(payload)).containsExactly(xp.toString());
    }

    // ---------------------------------------------------------------- opening paths

    @Test
    @DisplayName("items recorded before provisioning survive the activation of the resumed attempt")
    void recordedReservationSurvivesActivation() {
        UUID shield = UUID.randomUUID();
        UUID coins = UUID.randomUUID();
        List<ReservedItem> items = List.of(sampleReservation(shield, "ABSORB_FAILURE"),
                sampleReservation(coins, "BOOST_COINS"));
        UUID attemptId = provisioning(ChallengeType.THEORETICAL, ChallengeCategory.NORMAL);

        openingTransactions.recordReservation(attemptId, items, "hold-resumed");
        openingTransactions.activate(attemptId, ChallengeType.THEORETICAL, items, "hold-resumed");
        String payload = complete(attemptId, APPROVED_SCORE);

        assertThat(activeItems(payload)).containsExactly(shield.toString(), coins.toString());
    }

    @Test
    @DisplayName("activating the same attempt twice keeps the items of the first activation")
    void secondActivationKeepsTheItems() {
        UUID coins = UUID.randomUUID();
        UUID attemptId = provisioning(ChallengeType.THEORETICAL, ChallengeCategory.NORMAL);

        openingTransactions.activate(attemptId, ChallengeType.THEORETICAL,
                List.of(sampleReservation(coins, "BOOST_COINS")), null);
        openingTransactions.activate(attemptId, ChallengeType.THEORETICAL, List.of(), null);
        String payload = complete(attemptId, APPROVED_SCORE);

        assertThat(activeItems(payload)).containsExactly(coins.toString());
    }

    @Test
    @DisplayName("a recovery attempt opened without items reports none")
    void recoveryAttemptReportsNoItems() {
        UUID attemptId = provisioning(ChallengeType.THEORETICAL, ChallengeCategory.RECOVERY);
        openingTransactions.activate(attemptId, ChallengeType.THEORETICAL, List.of(), null);

        String payload = complete(attemptId, APPROVED_SCORE);

        assertThat(activeItems(payload)).isEmpty();
    }

    // ---------------------------------------------------------------- exceptional closures

    @Test
    @DisplayName("a cancelled attempt reports its reserved items, so Accounting can release them")
    void cancelledAttemptReportsItsItems() {
        UUID coins = UUID.randomUUID();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL, sampleReservation(coins, "BOOST_COINS"));

        exceptionalClosure.closeAsCancelled(attemptId, "teacher cancelled", null);

        String payload = onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(activeItems(payload)).containsExactly(coins.toString());
        assertThat(JsonPath.<Boolean>read(payload, "$.payload.resources.subtract_live")).isFalse();
    }

    @Test
    @DisplayName("a provisioning attempt cancelled after the reservation reports the items")
    void cancelledProvisioningReportsTheRecordedItems() {
        UUID shield = UUID.randomUUID();
        UUID attemptId = provisioning(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL);
        openingTransactions.recordReservation(attemptId,
                List.of(sampleReservation(shield, "ABSORB_FAILURE")), "hold-provisioning");

        assertThat(exceptionalClosure.closeProvisioningAsCancelled(attemptId, "workspace failed")).isTrue();

        String payload = onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED);
        assertThat(activeItems(payload)).containsExactly(shield.toString());
    }

    @Test
    @DisplayName("a provisioning attempt cancelled before any reservation reports no items")
    void cancelledProvisioningWithoutReservationReportsNone() {
        UUID attemptId = provisioning(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL);

        assertThat(exceptionalClosure.closeProvisioningAsCancelled(attemptId, "workspace failed")).isTrue();

        assertThat(activeItems(onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED))).isEmpty();
    }

    @Test
    @DisplayName("an attempt whose time ran out reports its items in the aborted event")
    void expiredAttemptReportsItsItems() {
        UUID xp = UUID.randomUUID();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL, sampleReservation(xp, "BOOST_XP"));
        AttemptEntity started = attemptRepository.findById(attemptId).orElseThrow();
        started.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        attemptRepository.saveAndFlush(started);

        assertThat(exceptionalClosure.closeActiveAsExpired(attemptId)).isTrue();

        assertThat(activeItems(onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED)))
                .containsExactly(xp.toString());
    }

    @Test
    @DisplayName("an attempt still within its time is not expired and publishes nothing")
    void attemptWithinItsTimeIsNotExpired() {
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL, sampleReservation(UUID.randomUUID(), "BOOST_XP"));
        AttemptEntity started = attemptRepository.findById(attemptId).orElseThrow();
        started.setExpiresAt(LocalDateTime.now().plusHours(1));
        attemptRepository.saveAndFlush(started);

        assertThat(exceptionalClosure.closeActiveAsExpired(attemptId)).isFalse();

        assertThat(closureEvents(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED)).isEmpty();
    }

    @Test
    @DisplayName("an attempt closed once is not closed again: the items travel in a single event")
    void closedAttemptIsNotCancelledAgain() {
        UUID coins = UUID.randomUUID();
        UUID attemptId = startWithItems(ChallengeType.THEORETICAL, sampleReservation(coins, "BOOST_COINS"));
        complete(attemptId, APPROVED_SCORE);

        exceptionalClosure.closeAsCancelled(attemptId, "late cancellation", null);

        assertThat(closureEvents(attemptId, ChallengeEventTypes.CHALLENGE_ABORTED)).isEmpty();
        assertThat(closureEvents(attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED)).hasSize(1);
    }

    // ---------------------------------------------------------------- helpers

    private String completeWithItems(ChallengeType type, String score, ReservedItem... items) {
        return complete(startWithItems(type, items), score);
    }

    private UUID startWithItems(ChallengeType type, ReservedItem... items) {
        UUID attemptId = provisioning(type, ChallengeCategory.NORMAL);
        List<ReservedItem> reserved = new ArrayList<>(Arrays.asList(items));
        AttemptEntity started = openingTransactions.activate(attemptId, type, reserved, null);
        assertThat(started.getStatus()).isEqualTo(AttemptStatus.STARTED);
        return attemptId;
    }

    private String complete(UUID attemptId, String score) {
        String key = submit(attemptId);
        boolean applied = completionService.process(attemptId, new ResultadoCorreccionRequest(
                new BigDecimal(score), null, key, OffsetDateTime.now()));
        assertThat(applied).isTrue();
        return onlyEvent(attemptId, ChallengeEventTypes.CHALLENGE_COMPLETED);
    }

    private String submit(UUID attemptId) {
        AttemptEntity started = attemptRepository.findById(attemptId).orElseThrow();
        String key = UUID.randomUUID().toString();
        started.setStatus(AttemptStatus.SUBMITTED);
        started.setCorrectionIdempotencyKey(key);
        started.setSubmittedAt(LocalDateTime.now());
        attemptRepository.saveAndFlush(started);
        return key;
    }

    private String onlyEvent(UUID attemptId, String eventType) {
        List<OutboxEventEntity> events = closureEvents(attemptId, eventType);
        assertThat(events).hasSize(1);
        return events.getFirst().getPayload();
    }

    private List<OutboxEventEntity> closureEvents(UUID attemptId, String eventType) {
        return outboxEventRepository.findAll().stream()
                .filter(event -> attemptId.equals(event.getAggregateId()))
                .filter(event -> eventType.equals(event.getEventType()))
                .toList();
    }

    private static List<String> instanceIds(ReservedItem... items) {
        return Arrays.stream(items).map(item -> item.itemInstanceId().toString()).toList();
    }

    private static List<String> activeItems(String payload) {
        return JsonPath.read(payload, ACTIVE_ITEM);
    }

    private UUID provisioning(ChallengeType type, ChallengeCategory category) {
        UUID challengeId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challengeRepository.saveAndFlush(ChallengeEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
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
                .difficulty(ChallengeDifficulty.BASIC)
                .approvalThreshold(60)
                .createdAt(now)
                .build());
        UUID attemptId = UUID.randomUUID();
        attemptRepository.saveAndFlush(AttemptEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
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
        return attemptId;
    }
}

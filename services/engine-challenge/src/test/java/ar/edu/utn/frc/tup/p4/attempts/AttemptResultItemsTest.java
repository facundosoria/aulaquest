package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ReservedItemResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Reserved and consumed items in the attempt result, so the summary does not wait for Accounting (#407, #476). */
@ExtendWith(MockitoExtension.class)
class AttemptResultItemsTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID SHIELD = UUID.randomUUID();
    private static final UUID BOOST = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private static final LocalDateTime AT = LocalDateTime.parse("2026-10-28T09:00:00");
    private static final ZoneId DUE_DATE_ZONE = ZoneId.of("America/Argentina/Buenos_Aires");

    @Mock
    private AttemptRepository attempts;
    @Mock
    private AttemptResultRepository results;
    @Mock
    private AttemptCriterionScoreRepository criterionScores;
    @Mock
    private CourseAccessClient courseAccess;
    @Mock
    private ChallengeRepository challenges;
    @Mock
    private ChallengeVersionRepository versions;
    @Mock
    private AttemptAcademicFrameQuery academicFrame;

    private final ObjectMapper mapper = new ObjectMapper();
    private AttemptQueryService service;

    @BeforeEach
    void setUp() {
        service = new AttemptQueryService(attempts, results, criterionScores, courseAccess,
                Clock.fixed(NOW, ZoneOffset.UTC), challenges, new AttemptExpirationProperties(24, 72), versions,
                academicFrame, null);
        lenient().when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(
                ChallengeEntity.builder().id(CHALLENGE_ID).organizationId(TestOrganizations.TEST_ORGANIZATION).type(ChallengeType.PRACTICAL).build()));
        lenient().when(versions.findById(VERSION_ID)).thenReturn(Optional.of(
                ChallengeVersionEntity.builder().id(VERSION_ID).build()));
    }

    private static AttemptEntity attempt(AttemptStatus status, String usedItems, String itemEffects) {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(1)
                .category(ChallengeCategory.NORMAL)
                .status(status)
                .startedAt(AT)
                .usedItems(usedItems)
                .itemEffects(itemEffects)
                .build();
    }

    private static AttemptResultEntity graded() {
        return graded(AcademicResultStatus.PASSED);
    }

    private static AttemptResultEntity graded(AcademicResultStatus verdict) {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .score(new BigDecimal("70"))
                .status(verdict)
                .idempotencyKey(ATTEMPT_ID.toString())
                .createdBy(STUDENT_ID)
                .build();
    }

    // Results visible only after the version closes; its due date is local to Buenos Aires.
    private void closingResultsAt(Instant closesAt) {
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .resultsVisibility(ResultsVisibility.AFTER_CLOSE)
                .dueDate(LocalDateTime.ofInstant(closesAt, DUE_DATE_ZONE))
                .build()));
    }

    private AttemptResultResponse resultOf(AttemptEntity attempt, AttemptResultEntity result) {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(results.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.ofNullable(result));
        return service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false);
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    @Test
    @DisplayName("A passed attempt shows the items it entered with, and its shield is not consumed (#476)")
    void passedAttemptShowsReservedItemsAndKeepsItsShield() {
        AttemptEntity passed = attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");
        passed.setLifeHoldId(UUID.randomUUID().toString());
        passed.setCoins(new BigDecimal("100.00"));
        passed.setExperience(250);

        AttemptResultResponse response = resultOf(passed, graded());

        assertThat(response.reservedItems())
                .extracting(ReservedItemResponse::itemInstanceId, ReservedItemResponse::itemEffect)
                .containsExactly(tuple(SHIELD, "ABSORB_FAILURE"), tuple(BOOST, "BOOST_XP"));
        assertThat(response.consumedItemIds()).containsExactly(BOOST);
        assertThat(response.coins()).isEqualByComparingTo("100.00");
        assertThat(response.experience()).isEqualTo(250);
        assertThat(response.reservedItems()).extracting(ReservedItemResponse::multiplier).containsOnlyNulls();
    }

    @Test
    void resultPublishesTheFrozenAccountingFactor() {
        var attempt = attempt(AttemptStatus.COMPLETED, BOOST.toString(), "BOOST_COINS");
        attempt.setReservedItemSnapshot(List.of(
                new ReservedItemSnapshot(BOOST, "BOOST_COINS", new BigDecimal("2.75"))));

        var response = resultOf(attempt, graded());

        assertThat(response.reservedItems().getFirst().multiplier()).isEqualByComparingTo("2.75");
        assertThat(json(response).get("reserved_items").get(0).get("multiplier").decimalValue())
                .isEqualByComparingTo("2.75");
    }

    @Test
    @DisplayName("A failed attempt with a life at stake consumes its shield along with its other items (#476)")
    void failedAttemptWithALifeAtStakeConsumesItsShield() {
        AttemptEntity failed = attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");
        failed.setLifeHoldId(UUID.randomUUID().toString());

        AttemptResultResponse response = resultOf(failed, graded(AcademicResultStatus.FAILED));

        assertThat(response.consumedItemIds()).containsExactly(SHIELD, BOOST);
    }

    @Test
    @DisplayName("A failed attempt without a life at stake keeps its shield (#476)")
    void failedAttemptWithoutALifeAtStakeKeepsItsShield() {
        AttemptResultResponse response = resultOf(
                attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP"),
                graded(AcademicResultStatus.FAILED));

        assertThat(response.consumedItemIds()).containsExactly(BOOST);
    }

    @Test
    @DisplayName("An attempt still in progress shows its items but has consumed none")
    void openAttemptShowsItemsButNothingConsumed() {
        AttemptResultResponse response = resultOf(
                attempt(AttemptStatus.STARTED, SHIELD.toString(), "ABSORB_FAILURE"), null);

        assertThat(response.reservedItems()).extracting(ReservedItemResponse::itemInstanceId).containsExactly(SHIELD);
        assertThat(response.consumedItemIds()).isEmpty();
    }

    @Test
    @DisplayName("While the result is hidden the consumed items are hidden too: a spent shield reveals a failure")
    void consumedItemsAreHiddenWhileTheResultIs() {
        closingResultsAt(NOW.plusSeconds(3600));
        AttemptEntity failed = attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");
        failed.setLifeHoldId(UUID.randomUUID().toString());

        AttemptResultResponse response = resultOf(failed, graded(AcademicResultStatus.FAILED));

        assertThat(response.verdict()).isNull();
        assertThat(response.consumedItemIds()).isNull();
        assertThat(response.reservedItems()).extracting(ReservedItemResponse::itemInstanceId)
                .containsExactly(SHIELD, BOOST);
        JsonNode body = json(response);
        assertThat(body.has("consumed_item_ids")).isTrue();
        assertThat(body.path("consumed_item_ids").isNull()).isTrue();
    }

    @Test
    @DisplayName("Once the result is published the consumed items show up with it")
    void consumedItemsShowUpWithThePublishedResult() {
        closingResultsAt(NOW.minusSeconds(3600));
        AttemptEntity failed = attempt(AttemptStatus.COMPLETED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");
        failed.setLifeHoldId(UUID.randomUUID().toString());

        AttemptResultResponse response = resultOf(failed, graded(AcademicResultStatus.FAILED));

        assertThat(response.verdict()).isEqualTo(AcademicResultStatus.FAILED);
        assertThat(response.consumedItemIds()).containsExactly(SHIELD, BOOST);
    }

    @Test
    @DisplayName("An attempt that closed without a verdict consumed nothing: Accounting returns its items")
    void attemptClosedWithoutAVerdictConsumedNothing() {
        AttemptEntity failed = attempt(AttemptStatus.FAILED, SHIELD + "," + BOOST, "ABSORB_FAILURE,BOOST_XP");
        failed.setClosureReason("EXPIRED");

        AttemptResultResponse response = resultOf(failed, null);

        assertThat(response.reservedItems()).extracting(ReservedItemResponse::itemInstanceId)
                .containsExactly(SHIELD, BOOST);
        assertThat(response.consumedItemIds()).isEmpty();
    }

    @Test
    @DisplayName("An attempt without items answers empty lists")
    void attemptWithoutItemsAnswersEmptyLists() {
        AttemptResultResponse response = resultOf(attempt(AttemptStatus.COMPLETED, null, null), graded());

        assertThat(response.reservedItems()).isEmpty();
        assertThat(response.consumedItemIds()).isEmpty();
    }

    @Test
    @DisplayName("The items travel in snake_case, never in camelCase")
    void itemsTravelInSnakeCase() {
        JsonNode body = json(resultOf(
                attempt(AttemptStatus.COMPLETED, BOOST.toString(), "BOOST_XP"), graded()));

        assertThat(body.path("reserved_items").get(0).path("item_instance_id").asText()).isEqualTo(BOOST.toString());
        assertThat(body.path("reserved_items").get(0).path("item_effect").asText()).isEqualTo("BOOST_XP");
        assertThat(body.path("consumed_item_ids").get(0).asText()).isEqualTo(BOOST.toString());
        assertThat(body.has("reservedItems")).isFalse();
        assertThat(body.has("consumedItemIds")).isFalse();
    }

    @Test
    @DisplayName("Empty item lists are written as empty arrays, not null")
    void emptyListsAreArrays() {
        JsonNode body = json(resultOf(attempt(AttemptStatus.STARTED, null, null), null));

        assertThat(body.path("reserved_items").isArray()).isTrue();
        assertThat(body.path("reserved_items")).isEmpty();
        assertThat(body.path("consumed_item_ids").isArray()).isTrue();
        assertThat(body.path("consumed_item_ids")).isEmpty();
    }
}

package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAcademicFrameQuery;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptQueryService;
import ar.edu.utn.frc.tup.p4.progress.service.AttemptOutcomeViews;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ResultsVisibility;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationRejectionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptReversalRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Timer, life at stake and Accounting liquidation in the attempt result (#491). */
@ExtendWith(MockitoExtension.class)
class AttemptResultAccountingFieldsTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID VERSION_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID CLOSURE_EVENT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-11-03T12:00:00Z");
    private static final Instant RECEIVED = Instant.parse("2026-11-03T11:00:00Z");
    private static final LocalDateTime AT = LocalDateTime.parse("2026-11-03T09:00:00");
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
    @Mock
    private AttemptLiquidationRejectionRepository rejections;
    @Mock
    private AttemptLiquidationConfirmationRepository confirmations;
    @Mock
    private AttemptReversalRepository reversals;
    @Mock
    private AttemptGradeRevisionRepository revisions;

    private final ObjectMapper mapper = new ObjectMapper();
    private AttemptQueryService service;

    @BeforeEach
    void setUp() {
        service = new AttemptQueryService(attempts, results, criterionScores, courseAccess,
                Clock.fixed(NOW, ZoneOffset.UTC), challenges, new AttemptExpirationProperties(24, 72), versions,
                academicFrame, null);
        service.setOutcomeViews(new AttemptOutcomeViews(rejections, confirmations, reversals, revisions, mapper));
        lenient().when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.of(ChallengeEntity.builder()
                .id(CHALLENGE_ID).organizationId(TestOrganizations.TEST_ORGANIZATION)
                .type(ChallengeType.THEORETICAL).build()));
        lenient().when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of());
        lenient().when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of());
    }

    private static AttemptEntity attempt(ChallengeCategory category, Integer number) {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(VERSION_ID)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(STUDENT_ID)
                .courseId(COURSE_ID)
                .attemptNumber(number)
                .category(category)
                .status(AttemptStatus.COMPLETED)
                .startedAt(AT)
                .build();
    }

    private static AttemptEntity normalAttempt() {
        return attempt(ChallengeCategory.NORMAL, 1);
    }

    private static AttemptResultEntity graded(AcademicResultStatus verdict) {
        return AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(ATTEMPT_ID)
                .score(new BigDecimal("40"))
                .status(verdict)
                .idempotencyKey(ATTEMPT_ID.toString())
                .createdBy(STUDENT_ID)
                .build();
    }

    private void pinned(Integer versionTimer, LocalDateTime dueDate, ResultsVisibility visibility) {
        when(versions.findById(VERSION_ID)).thenReturn(Optional.of(ChallengeVersionEntity.builder()
                .id(VERSION_ID)
                .timeLimitMinutes(versionTimer)
                .dueDate(dueDate)
                .resultsVisibility(visibility)
                .build()));
    }

    private void pinned(Integer versionTimer) {
        pinned(versionTimer, null, null);
    }

    private AttemptResultResponse resultOf(AttemptEntity attempt) {
        return resultOf(attempt, graded(AcademicResultStatus.FAILED));
    }

    private AttemptResultResponse resultOf(AttemptEntity attempt, AttemptResultEntity result) {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(results.findByAttemptId(ATTEMPT_ID)).thenReturn(Optional.ofNullable(result));
        return service.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION,
                true, false);
    }

    private JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static AttemptLiquidationConfirmationEntity confirmation(UUID eventId, Instant receivedAt) {
        return new AttemptLiquidationConfirmationEntity(eventId, CLOSURE_EVENT, ATTEMPT_ID, receivedAt);
    }

    private static AttemptLiquidationRejectionEntity rejection(UUID eventId, String reason, Instant receivedAt) {
        return new AttemptLiquidationRejectionEntity(eventId, CLOSURE_EVENT, ATTEMPT_ID, reason,
                "[\"payload.coins\"]", receivedAt);
    }

    // ---- time_limit_minutes ----

    @Test
    @DisplayName("The node timer wins over the version timer")
    void nodeTimerWins() {
        pinned(30);
        AttemptEntity attempt = normalAttempt();
        attempt.setNodeTimeLimitMinutes(45);

        assertThat(resultOf(attempt).timeLimitMinutes()).isEqualTo(45);
    }

    @Test
    @DisplayName("Without a node timer the pinned version timer is returned")
    void versionTimerWithoutNodeTimer() {
        pinned(30);

        assertThat(resultOf(normalAttempt()).timeLimitMinutes()).isEqualTo(30);
    }

    @ParameterizedTest(name = "version timer {0} minutes")
    @CsvSource({"1", "15", "60", "90", "240"})
    @DisplayName("Every version timer travels unchanged")
    void versionTimerValues(int minutes) {
        pinned(minutes);

        assertThat(resultOf(normalAttempt()).timeLimitMinutes()).isEqualTo(minutes);
    }

    @ParameterizedTest(name = "node {0} over version {1}")
    @CsvSource({"10, 30", "45, 30", "120, 5", "1, 240", "30, 30"})
    @DisplayName("Every node timer replaces the version timer")
    void nodeTimerValues(int node, int version) {
        pinned(version);
        AttemptEntity attempt = normalAttempt();
        attempt.setNodeTimeLimitMinutes(node);

        assertThat(resultOf(attempt).timeLimitMinutes()).isEqualTo(node);
    }

    @Test
    @DisplayName("The node timer applies even when the version has no timer")
    void nodeTimerWithoutVersionTimer() {
        pinned(null);
        AttemptEntity attempt = normalAttempt();
        attempt.setNodeTimeLimitMinutes(20);

        assertThat(resultOf(attempt).timeLimitMinutes()).isEqualTo(20);
    }

    @Test
    @DisplayName("Without any timer the field is null, even when the challenge has a due date")
    void noTimerIgnoresTheDueDate() {
        pinned(null, LocalDateTime.ofInstant(NOW.plusSeconds(5 * 24 * 3600), DUE_DATE_ZONE), null);

        assertThat(resultOf(normalAttempt()).timeLimitMinutes()).isNull();
    }

    @Test
    @DisplayName("Without any timer the field is null")
    void noTimerIsNull() {
        pinned(null);

        assertThat(resultOf(normalAttempt()).timeLimitMinutes()).isNull();
    }

    @Test
    @DisplayName("Without the pinned version only the frozen node timer answers")
    void missingVersionKeepsTheNodeTimer() {
        when(versions.findById(VERSION_ID)).thenReturn(Optional.empty());
        AttemptEntity attempt = normalAttempt();
        attempt.setNodeTimeLimitMinutes(25);

        assertThat(resultOf(attempt).timeLimitMinutes()).isEqualTo(25);
    }

    @Test
    @DisplayName("Without the pinned version and without a node timer the field is null")
    void missingVersionWithoutNodeTimerIsNull() {
        when(versions.findById(VERSION_ID)).thenReturn(Optional.empty());

        assertThat(resultOf(normalAttempt()).timeLimitMinutes()).isNull();
    }

    @Test
    @DisplayName("Changing the node configuration after opening does not change the frozen timer")
    void frozenNodeTimerSurvivesLaterChanges() {
        pinned(30);
        AttemptEntity attempt = normalAttempt();
        attempt.setNodeTimeLimitMinutes(45);
        // The version timer changed later; the attempt keeps the node value it froze.
        pinned(90);

        assertThat(resultOf(attempt).timeLimitMinutes()).isEqualTo(45);
    }

    @Test
    @DisplayName("The timer is shown while the verdict is hidden")
    void timerVisibleWhileResultHidden() {
        pinned(30, LocalDateTime.ofInstant(NOW.plusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);

        AttemptResultResponse response = resultOf(normalAttempt());

        assertThat(response.verdict()).isNull();
        assertThat(response.timeLimitMinutes()).isEqualTo(30);
    }

    // ---- life_at_stake ----

    @Test
    @DisplayName("A reserved life hold puts a life at stake")
    void lifeHoldMeansLifeAtStake() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 3);
        attempt.setLifeHoldId("hold-1");

        assertThat(resultOf(attempt).lifeAtStake()).isTrue();
    }

    @Test
    @DisplayName("A NORMAL attempt inside the retry budget has no life at stake")
    void normalAttemptWithRetriesLeft() {
        pinned(null);

        assertThat(resultOf(attempt(ChallengeCategory.NORMAL, 1)).lifeAtStake()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ChallengeCategory.class, names = {"LLM", "RECOVERY"})
    @DisplayName("LLM and RECOVERY attempts never put a life at stake")
    void llmAndRecoveryNeverStakeALife(ChallengeCategory category) {
        pinned(null);

        assertThat(resultOf(attempt(category, null)).lifeAtStake()).isFalse();
    }

    @Test
    @DisplayName("An exam attempt without a hold has no life at stake")
    void examAttemptWithoutHold() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 5);
        attempt.setNodeExamMode(Boolean.TRUE);
        attempt.setExpiresAt(LocalDateTime.parse("2026-11-03T13:00:00"));

        AttemptResultResponse response = resultOf(attempt);

        // The exam hides its verdict until the session closes, but the life field still answers.
        assertThat(response.verdict()).isNull();
        assertThat(response.lifeAtStake()).isFalse();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = ChallengeCategory.class, names = {"LLM", "RECOVERY"})
    @DisplayName("LLM and RECOVERY attempts have no life at stake even with a hold, as the closure releases it")
    void llmAndRecoveryWithHoldHaveNoLifeAtStake(ChallengeCategory category) {
        pinned(null);
        AttemptEntity attempt = attempt(category, null);
        attempt.setLifeHoldId("hold-" + category);

        assertThat(resultOf(attempt).lifeAtStake()).isFalse();
    }

    @Test
    @DisplayName("An exam attempt with a surviving hold has no life at stake, as the closure never settles it")
    void examAttemptWithHoldHasNoLifeAtStake() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 5);
        attempt.setExam(true);
        attempt.setLifeHoldId("hold-exam");

        assertThat(resultOf(attempt).lifeAtStake()).isFalse();
    }

    @Test
    @DisplayName("An exam in an open session with a hold has no life at stake while its verdict is hidden")
    void openExamWithHoldHasNoLifeAtStake() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 5);
        attempt.setExam(true);
        attempt.setNodeExamMode(Boolean.TRUE);
        attempt.setExpiresAt(LocalDateTime.parse("2026-11-03T13:00:00"));
        attempt.setLifeHoldId("hold-exam");

        AttemptResultResponse response = resultOf(attempt);

        assertThat(response.verdict()).isNull();
        assertThat(response.lifeAtStake()).isFalse();
    }

    @Test
    @DisplayName("A NORMAL attempt that is not an exam keeps its life at stake with a hold")
    void normalNonExamWithHoldKeepsLifeAtStake() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 4);
        attempt.setExam(false);
        attempt.setLifeHoldId("hold-normal");

        assertThat(resultOf(attempt).lifeAtStake()).isTrue();
    }

    @Test
    @DisplayName("An attempt without a category is read as NORMAL and keeps its life at stake with a hold")
    void legacyAttemptWithoutCategory() {
        pinned(null);
        AttemptEntity attempt = attempt(null, 3);
        attempt.setLifeHoldId("hold-legacy");

        assertThat(resultOf(attempt).lifeAtStake()).isTrue();
    }

    @Test
    @DisplayName("The life at stake is returned while the verdict is hidden")
    void lifeAtStakeVisibleWhileResultHidden() {
        pinned(null, LocalDateTime.ofInstant(NOW.plusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 2);
        attempt.setLifeHoldId("hold-2");

        AttemptResultResponse response = resultOf(attempt);

        assertThat(response.verdict()).isNull();
        assertThat(response.consumedItemIds()).isNull();
        assertThat(response.lifeAtStake()).isTrue();
    }

    @Test
    @DisplayName("An attempt still being opened has no hold yet, so no life at stake")
    void provisioningAttemptHasNoHoldYet() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 3);
        attempt.setStatus(AttemptStatus.PROVISIONING);

        assertThat(resultOf(attempt, null).lifeAtStake()).isFalse();
    }

    @Test
    @DisplayName("A passed attempt with a hold still reports the life it put at stake")
    void passedAttemptKeepsLifeAtStake() {
        pinned(null);
        AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, 3);
        attempt.setLifeHoldId("hold-3");

        assertThat(resultOf(attempt, graded(AcademicResultStatus.PASSED)).lifeAtStake()).isTrue();
    }

    // ---- accounting_settlement / accounting_rejection ----

    @Test
    @DisplayName("Without an Accounting answer both liquidation fields are null")
    void noAccountingAnswer() {
        pinned(null);

        AttemptResultResponse response = resultOf(normalAttempt());

        assertThat(response.accountingSettlement()).isNull();
        assertThat(response.accountingRejection()).isNull();
    }

    @Test
    @DisplayName("LIQUIDATION_APPLIED fills the settlement even when nothing moved")
    void appliedLiquidationWithoutMovements() {
        pinned(null);
        UUID eventId = UUID.randomUUID();
        when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of(confirmation(eventId, RECEIVED)));
        AttemptEntity attempt = normalAttempt();
        attempt.setCoins(BigDecimal.ZERO);

        AttemptResultResponse response = resultOf(attempt);

        assertThat(response.accountingSettlement()).isNotNull();
        assertThat(response.accountingSettlement().eventId()).isEqualTo(eventId);
        assertThat(response.accountingSettlement().closureEventId()).isEqualTo(CLOSURE_EVENT);
        assertThat(response.accountingSettlement().receivedAt()).isEqualTo(RECEIVED);
        assertThat(response.accountingRejection()).isNull();
    }

    @Test
    @DisplayName("LIQUIDATION_REJECTED fills the rejection")
    void rejectedLiquidation() {
        pinned(null);
        UUID eventId = UUID.randomUUID();
        when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(eventId, "INVALID_PAYLOAD", RECEIVED)));

        AttemptResultResponse response = resultOf(normalAttempt());

        assertThat(response.accountingSettlement()).isNull();
        assertThat(response.accountingRejection()).isNotNull();
        assertThat(response.accountingRejection().eventId()).isEqualTo(eventId);
        assertThat(response.accountingRejection().reason()).isEqualTo("INVALID_PAYLOAD");
        assertThat(response.accountingRejection().invalidFields()).containsExactly("payload.coins");
    }

    @Test
    @DisplayName("A rejection over the awarded coins is hidden while the verdict is, since it reveals a pass")
    void rejectionHiddenWhileResultHidden() {
        pinned(null, LocalDateTime.ofInstant(NOW.plusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);
        lenient().when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_COINS_AWARDED", RECEIVED)));

        AttemptResultResponse response = resultOf(normalAttempt(), graded(AcademicResultStatus.PASSED));

        assertThat(response.verdict()).isNull();
        assertThat(response.accountingRejection()).isNull();
    }

    @Test
    @DisplayName("A rejection is hidden during an open exam session")
    void rejectionHiddenDuringOpenExam() {
        pinned(null);
        AttemptEntity attempt = normalAttempt();
        attempt.setNodeExamMode(Boolean.TRUE);
        attempt.setExpiresAt(LocalDateTime.parse("2026-11-03T13:00:00"));
        lenient().when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_COINS_AWARDED", RECEIVED)));

        AttemptResultResponse response = resultOf(attempt, graded(AcademicResultStatus.PASSED));

        assertThat(response.verdict()).isNull();
        assertThat(response.accountingRejection()).isNull();
    }

    @Test
    @DisplayName("Once the results are visible the same rejection is returned with its reason")
    void rejectionVisibleAfterTheChallengeCloses() {
        pinned(null, LocalDateTime.ofInstant(NOW.minusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);
        when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_COINS_AWARDED", RECEIVED)));

        AttemptResultResponse response = resultOf(normalAttempt(), graded(AcademicResultStatus.PASSED));

        assertThat(response.verdict()).isEqualTo(AcademicResultStatus.PASSED);
        assertThat(response.accountingRejection().reason()).isEqualTo("INVALID_COINS_AWARDED");
    }

    @Test
    @DisplayName("The settlement stays visible while the rejection is hidden")
    void settlementVisibleRejectionHidden() {
        pinned(null, LocalDateTime.ofInstant(NOW.plusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);
        when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(confirmation(UUID.randomUUID(), RECEIVED.plusSeconds(60))));
        lenient().when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_COINS_AWARDED", RECEIVED)));

        AttemptResultResponse response = resultOf(normalAttempt(), graded(AcademicResultStatus.PASSED));

        assertThat(response.accountingSettlement()).isNotNull();
        assertThat(response.accountingRejection()).isNull();
    }

    @Test
    @DisplayName("A hidden rejection travels as an explicit null on the wire")
    void hiddenRejectionWireNull() {
        pinned(null, LocalDateTime.ofInstant(NOW.plusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);
        lenient().when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_COINS_AWARDED", RECEIVED)));

        JsonNode tree = json(resultOf(normalAttempt(), graded(AcademicResultStatus.PASSED)));

        assertThat(tree.has("accounting_rejection")).isTrue();
        assertThat(tree.get("accounting_rejection").isNull()).isTrue();
        assertThat(tree.toString()).doesNotContain("INVALID_COINS_AWARDED");
    }

    @Test
    @DisplayName("With several confirmations the newest one is returned")
    void newestConfirmationWins() {
        pinned(null);
        UUID older = UUID.randomUUID();
        UUID newer = UUID.randomUUID();
        when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of(
                confirmation(newer, RECEIVED.plusSeconds(60)), confirmation(older, RECEIVED)));

        assertThat(resultOf(normalAttempt()).accountingSettlement().eventId()).isEqualTo(newer);
    }

    @Test
    @DisplayName("With several rejections the newest one is returned")
    void newestRejectionWins() {
        pinned(null);
        UUID older = UUID.randomUUID();
        UUID newer = UUID.randomUUID();
        when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID))).thenReturn(List.of(
                rejection(older, "OLD", RECEIVED), rejection(newer, "NEW", RECEIVED.plusSeconds(60))));

        assertThat(resultOf(normalAttempt()).accountingRejection().reason()).isEqualTo("NEW");
    }

    @Test
    @DisplayName("A rejection followed by a confirmation shows both answers")
    void rejectionThenConfirmation() {
        pinned(null);
        when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_PAYLOAD", RECEIVED)));
        when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(confirmation(UUID.randomUUID(), RECEIVED.plusSeconds(120))));

        AttemptResultResponse response = resultOf(normalAttempt());

        assertThat(response.accountingRejection()).isNotNull();
        assertThat(response.accountingSettlement()).isNotNull();
    }

    @Test
    @DisplayName("The liquidation is shown while the verdict is hidden, like the attempt detail")
    void liquidationVisibleWhileResultHidden() {
        pinned(null, LocalDateTime.ofInstant(NOW.plusSeconds(3600), DUE_DATE_ZONE), ResultsVisibility.AFTER_CLOSE);
        when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(confirmation(UUID.randomUUID(), RECEIVED)));

        AttemptResultResponse response = resultOf(normalAttempt());

        assertThat(response.verdict()).isNull();
        assertThat(response.accountingSettlement()).isNotNull();
    }

    @Test
    @DisplayName("Without the outcome reads wired the liquidation fields are null")
    void sliceWithoutOutcomeViews() {
        service.setOutcomeViews(null);
        pinned(null);

        AttemptResultResponse response = resultOf(normalAttempt());

        assertThat(response.accountingSettlement()).isNull();
        assertThat(response.accountingRejection()).isNull();
    }

    @Test
    @DisplayName("The liquidation is read for an attempt still waiting for correction")
    void liquidationWithoutResult() {
        pinned(null);
        AttemptEntity attempt = normalAttempt();
        attempt.setStatus(AttemptStatus.SUBMITTED);

        AttemptResultResponse response = resultOf(attempt, null);

        assertThat(response.accountingSettlement()).isNull();
        assertThat(response.lifeAtStake()).isFalse();
    }

    // ---- wire names ----

    @Test
    @DisplayName("The four fields travel in snake_case")
    void wireNames() {
        pinned(30);
        AttemptEntity attempt = normalAttempt();
        attempt.setLifeHoldId("hold-4");
        when(confirmations.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(confirmation(UUID.randomUUID(), RECEIVED)));

        JsonNode tree = json(resultOf(attempt));

        assertThat(tree.get("time_limit_minutes").asInt()).isEqualTo(30);
        assertThat(tree.get("life_at_stake").asBoolean()).isTrue();
        assertThat(tree.get("accounting_settlement").get("closure_event_id").asText())
                .isEqualTo(CLOSURE_EVENT.toString());
        assertThat(tree.has("accounting_rejection")).isTrue();
        assertThat(tree.get("accounting_rejection").isNull()).isTrue();
        assertThat(tree.has("timeLimitMinutes")).isFalse();
        assertThat(tree.has("lifeAtStake")).isFalse();
    }

    @Test
    @DisplayName("Without a timer the wire field is an explicit null")
    void wireTimerNull() {
        pinned(null);

        JsonNode tree = json(resultOf(normalAttempt()));

        assertThat(tree.has("time_limit_minutes")).isTrue();
        assertThat(tree.get("time_limit_minutes").isNull()).isTrue();
        assertThat(tree.get("life_at_stake").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("A rejection travels with its snake_case members")
    void wireRejection() {
        pinned(null);
        when(rejections.findByAttemptIdIn(List.of(ATTEMPT_ID)))
                .thenReturn(List.of(rejection(UUID.randomUUID(), "INVALID_PAYLOAD", RECEIVED)));

        JsonNode tree = json(resultOf(normalAttempt()));

        assertThat(tree.get("accounting_rejection").get("reason").asText()).isEqualTo("INVALID_PAYLOAD");
        assertThat(tree.get("accounting_settlement").isNull()).isTrue();
    }
}

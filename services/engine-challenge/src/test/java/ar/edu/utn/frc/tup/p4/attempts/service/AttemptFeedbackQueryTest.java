package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptFeedbackSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationConfirmationResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptLiquidationRejectionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectificationSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptRectifiedCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResultResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ExperienceBreakdownResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptCriterionResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.CriterionSource;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.FeedbackState;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalFeedbackItemResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.ObjectMapper;

/** Verifies the summary and the review the engine composes for an attempt (#316). */
@ExtendWith(MockitoExtension.class)
class AttemptFeedbackQueryTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final String CORRECTION = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
    private static final String OTHER_CORRECTION = "22222222-2222-4222-8222-222222222222";
    private static final String LANGUAGE = "en-US";

    @Mock
    private AttemptRepository attempts;
    @Mock
    private ChallengeRepository challenges;
    @Mock
    private AttemptQueryService results;
    @Mock
    private GatewayPracticalCorrectionClient corrections;

    private AttemptFeedbackQuery query;
    private AttemptEntity attempt;

    @BeforeEach
    void setUp() {
        query = new AttemptFeedbackQuery(attempts, challenges, results, corrections);
        attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(ATTEMPT_ID).challengeId(CHALLENGE_ID).studentId(STUDENT_ID)
                .status(AttemptStatus.COMPLETED).correctionId(CORRECTION).build();
        lenient().when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        challengeType(ChallengeType.PRACTICAL);
        visibleResult(CORRECTION);
    }

    // --- Fixtures ----------------------------------------------------------------------------

    private void challengeType(ChallengeType type) {
        lenient().when(challenges.findById(CHALLENGE_ID))
                .thenReturn(Optional.of(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION).id(CHALLENGE_ID).type(type).build()));
    }

    private static AttemptResultResponse result(String correctionId, BigDecimal score) {
        return new AttemptResultResponse(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, UUID.randomUUID(), 1,
                ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, LocalDateTime.now(), LocalDateTime.now(),
                LocalDateTime.now(), 600L, score, score == null ? null : AcademicResultStatus.PASSED,
                null, null, null, null, null, null, null, null, null, correctionId, null, null, null,
                List.of(), null, null, List.of(), List.of(), null, null, false, null, null, null, null, null);
    }

    private void visibleResult(String correctionId) {
        lenient().when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(result(correctionId, new BigDecimal("85.00")));
    }

    private static PracticalFeedbackItemResponse item(String message) {
        return new PracticalFeedbackItemResponse("CASE", "ALL_CASES_PASSED", "INFO", "CORRECTNESS", "Main.java",
                "solve", 7, 3, message, "ALL_CASES_PASSED", Map.of("cases", 1));
    }

    private static List<PracticalFeedbackItemResponse> items(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(index -> item("item " + index)).toList();
    }

    private static PracticalCorrectionDetailResponse detail(List<PracticalFeedbackItemResponse> items) {
        return detail(items, "[{\"dimension\":\"CORRECTNESS\"}]");
    }

    private static PracticalCorrectionDetailResponse detail(List<PracticalFeedbackItemResponse> items,
            String dimensions) {
        ObjectMapper mapper = new ObjectMapper();
        return new PracticalCorrectionDetailResponse(CORRECTION, ATTEMPT_ID.toString(), "COMPLETED", "PASSED",
                new BigDecimal("90"), null, List.of("ok"), items,
                mapper.readTree(dimensions), mapper.readTree("{\"mode\":\"preset\"}"),
                "abc123", Instant.parse("2026-09-25T10:00:00Z"), null);
    }

    private static AttemptResultResponse resultWithBaseBreakdown() {
        AttemptResultResponse base = result(CORRECTION, new BigDecimal("85.00"));
        return new AttemptResultResponse(base.attemptId(), base.challengeId(), base.studentId(), base.courseId(),
                base.attemptNumber(), base.category(), base.status(), base.startedAt(), base.submittedAt(),
                base.completedAt(), base.resolutionDurationSeconds(), base.score(), base.verdict(), base.coins(),
                74, base.maxExperience(), base.approvalThreshold(), base.maxScore(), base.thresholdInclusive(),
                base.requiredMinimumsMet(), base.closureReason(), base.correctionDeadline(), base.correctionId(),
                base.countedScore(), base.nodeId(), base.rectification(), List.of(),
                new ExperienceBreakdownResponse(74,
                        List.of(new ExperienceBreakdownResponse.Row("base", new BigDecimal("70.00"))),
                        List.of(new ExperienceBreakdownResponse.Modifier("ITEM_XP_BOOST", null, "XP_BOOST",
                                new BigDecimal("1.1"), 4))), base.streaks(), List.of(), List.of(), null, null, false,
                null, null, null, null, null);
    }

    private AttemptFeedbackSummaryResponse summary() {
        return query.summary(ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, LANGUAGE);
    }

    private AttemptReviewResponse review() {
        return query.review(ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, LANGUAGE);
    }

    // --- Summary -------------------------------------------------------------------------------

    @Test
    void aSummaryUsesTema05SummaryWhenItIsOfTheSameCorrection() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(new PracticalCorrectionSummaryResponse(CORRECTION, items(2))));

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(summary.correctionId()).isEqualTo(CORRECTION);
        assertThat(summary.summaryItems()).extracting("message").containsExactly("item 1", "item 2");
        verify(corrections, never()).findById(any(), any(), any());
    }

    @Test
    void aSummaryOfAnotherCorrectionIsNotShownAndTheStoredOneIsRead() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(new PracticalCorrectionSummaryResponse(OTHER_CORRECTION, items(1))));
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(5))));

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(summary.summaryItems()).hasSize(3)
                .extracting("message").containsExactly("item 1", "item 2", "item 3");
    }

    @Test
    void aMissingTema05SummaryFallsBackToTheStoredCorrection() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(1))));

        assertThat(summary().summaryItems()).hasSize(1);
    }

    @Test
    void aSummaryNeverShowsMoreThanThreeFindings() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(new PracticalCorrectionSummaryResponse(CORRECTION, items(6))));

        assertThat(summary().summaryItems()).hasSize(AttemptFeedbackQuery.SUMMARY_ITEMS);
    }

    @Test
    void aCorrectionWithoutFindingsIsAvailableAndEmpty() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(new PracticalCorrectionSummaryResponse(CORRECTION, null)));

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(summary.summaryItems()).isEmpty();
    }

    @Test
    void aSummaryItemKeepsItsLocationCodeAndParams() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(new PracticalCorrectionSummaryResponse(CORRECTION, items(1))));

        assertThat(summary().summaryItems()).singleElement().satisfies(found -> {
            assertThat(found.file()).isEqualTo("Main.java");
            assertThat(found.method()).isEqualTo("solve");
            assertThat(found.line()).isEqualTo(7);
            assertThat(found.column()).isEqualTo(3);
            assertThat(found.code()).isEqualTo("ALL_CASES_PASSED");
            assertThat(found.params()).containsEntry("cases", 1);
        });
    }

    @Test
    void anUnavailableTema05KeepsTheAcademicResult() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenThrow(new ResourceAccessException("timeout"));

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.TEMPORARILY_UNAVAILABLE);
        assertThat(summary.result().score()).isEqualByComparingTo("85.00");
        assertThat(summary.summaryItems()).isEmpty();
    }

    @Test
    void aStoredCorrectionTema05NoLongerHasIsTemporarilyUnavailable() {
        when(corrections.findSummary(ATTEMPT_ID, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());

        assertThat(summary().feedbackState()).isEqualTo(FeedbackState.TEMPORARILY_UNAVAILABLE);
    }

    // --- States decided by the engine ------------------------------------------------------------

    @Test
    void aTheoreticalAttemptHasNoPracticalFeedback() {
        challengeType(ChallengeType.THEORETICAL);

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.NOT_PRACTICAL);
        assertThat(summary.result()).isNotNull();
        verifyNoInteractions(corrections);
    }

    @Test
    void anUnknownChallengeIsTreatedAsNotPractical() {
        when(challenges.findById(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThat(summary().feedbackState()).isEqualTo(FeedbackState.NOT_PRACTICAL);
        verifyNoInteractions(corrections);
    }

    @Test
    void anOpenAttemptIsNotCorrectedYet() {
        attempt.setCorrectionId(null);
        attempt.setStatus(AttemptStatus.STARTED);
        visibleResult(null);

        assertThat(summary().feedbackState()).isEqualTo(FeedbackState.NOT_CORRECTED);
        verifyNoInteractions(corrections);
    }

    @Test
    void aSubmittedAttemptIsNotCorrectedYet() {
        attempt.setCorrectionId(null);
        attempt.setStatus(AttemptStatus.SUBMITTED);
        visibleResult(null);

        assertThat(review().feedbackState()).isEqualTo(FeedbackState.NOT_CORRECTED);
    }

    @Test
    void aClosedAttemptWithoutReferenceIsHistorical() {
        attempt.setCorrectionId(null);
        visibleResult(null);

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.NO_HISTORICAL_REFERENCE);
        assertThat(summary.correctionId()).isNull();
        verifyNoInteractions(corrections);
    }

    @Test
    void aHiddenResultWithholdsItsFeedbackAndReference() {
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false)).thenReturn(result(null, null));

        AttemptFeedbackSummaryResponse summary = summary();

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.WITHHELD_BY_POLICY);
        assertThat(summary.correctionId()).isNull();
        assertThat(summary.result().score()).isNull();
        verifyNoInteractions(corrections);
    }

    // --- Review ----------------------------------------------------------------------------------

    @Test
    void aReviewReadsTheStoredCorrectionAndKeepsTheAcademicResult() {
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(4))));

        AttemptReviewResponse review = review();

        assertThat(review.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(review.correctionId()).isEqualTo(CORRECTION);
        assertThat(review.result().score()).isEqualByComparingTo("85.00");
        assertThat(review.correction().technicalQuality()).isEqualByComparingTo("90");
        assertThat(review.correction().technicalVerdict()).isEqualTo("PASSED");
        assertThat(review.correction().scoreMax()).isEqualTo(100);
        assertThat(review.correction().feedbackItems()).hasSize(4);
        assertThat(review.correction().feedback()).containsExactly("ok");
        assertThat(review.correction().submittedSha()).isEqualTo("abc123");
        assertThat(review.correction().evaluatedAt()).isEqualTo(Instant.parse("2026-09-25T10:00:00Z"));
    }

    @Test
    void aReviewPassesTheDimensionsAndRubricThrough() {
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(1))));

        AttemptReviewResponse review = review();

        assertThat(review.correction().rubric().path("mode").asText()).isEqualTo("preset");
        assertThat(review.correction().dimensions().get(0).path("dimension").asText()).isEqualTo("CORRECTNESS");
    }

    @Test
    void aReviewKeepsTheDimensionExplanationsAndTheStaticEvidenceExactlyAsPracticalPublishesThem() {
        String dimensions = "[{\"dimension\":\"COMPLEXITY\",\"state\":\"COMPLETED\",\"sub_score\":84.02,"
                + "\"description\":\"Complejidad estructural del codigo.\","
                + "\"evidence\":{\"cyclomatic_complexity\":6,\"max_nesting_depth\":2,\"issue_count\":0}},"
                + "{\"dimension\":\"STYLE\",\"state\":\"NOT_APPLICABLE\",\"reason\":\"NO_STATIC_ANALYZER\","
                + "\"description\":\"Se revisan nombres y largo de metodos.\"}]";
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(detail(items(1), dimensions)));

        var reviewed = review().correction().dimensions();

        var complexity = reviewed.get(0);
        assertThat(complexity.path("description").asText()).isEqualTo("Complejidad estructural del codigo.");
        assertThat(complexity.path("evidence").path("cyclomatic_complexity").asInt()).isEqualTo(6);
        assertThat(complexity.path("evidence").path("max_nesting_depth").asInt()).isEqualTo(2);
        // A clean result is a zero, not an absent value: the reader tells "nothing found" from "not measured".
        assertThat(complexity.path("evidence").path("issue_count").isInt()).isTrue();
        assertThat(complexity.path("evidence").path("issue_count").asInt()).isZero();
        assertThat(reviewed.get(1).path("reason").asText()).isEqualTo("NO_STATIC_ANALYZER");
        assertThat(reviewed.get(1).path("description").asText()).isEqualTo("Se revisan nombres y largo de metodos.");
    }

    @Test
    void aReviewSplitsBaseExperienceByApplicableDimensionContributionsAndKeepsModifiersSeparate() {
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(resultWithBaseBreakdown());
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(0),
                "[{\"dimension\":\"CORRECTNESS\",\"weight\":60,\"contribution\":80},"
                        + "{\"dimension\":\"STYLE\",\"weight\":40,\"contribution\":20},"
                        + "{\"dimension\":\"COMPLEXITY\",\"weight\":0,\"contribution\":0},"
                        + "{\"dimension\":\"PERFORMANCE\",\"weight\":0,\"contribution\":0,"
                        + "\"outcome\":\"NOT_APPLICABLE\"}]")));

        ExperienceBreakdownResponse breakdown = review().result().experienceBreakdown();

        assertThat(breakdown.rows()).extracting(ExperienceBreakdownResponse.Row::rowId)
                .containsExactly("dimension-CORRECTNESS", "dimension-STYLE");
        assertThat(breakdown.rows()).extracting(ExperienceBreakdownResponse.Row::xpAwarded)
                .containsExactly(new BigDecimal("56.00"), new BigDecimal("14.00"));
        assertThat(breakdown.rows().stream().map(ExperienceBreakdownResponse.Row::xpAwarded)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("70");
        assertThat(breakdown.totalAwarded()).isEqualTo(74);
        assertThat(breakdown.modifiers()).hasSize(1);
    }

    @Test
    void aReviewKeepsAnApplicableWeightedDimensionThatContributesNothingAtZeroExperience() {
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(resultWithBaseBreakdown());
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(0),
                "[{\"dimension\":\"STYLE\",\"weight\":40,\"contribution\":0,\"status\":\"COMPLETED\"},"
                        + "{\"dimension\":\"CORRECTNESS\",\"weight\":60,\"contribution\":80},"
                        + "{\"dimension\":\"COMPLEXITY\",\"weight\":0,\"contribution\":0}]")));

        ExperienceBreakdownResponse breakdown = review().result().experienceBreakdown();

        assertThat(breakdown.rows()).containsExactly(
                new ExperienceBreakdownResponse.Row("dimension-STYLE", new BigDecimal("0.00")),
                new ExperienceBreakdownResponse.Row("dimension-CORRECTNESS", new BigDecimal("70.00")));
    }

    @Test
    void aReviewKeepsBaseWhenEveryApplicableDimensionContributesNothing() {
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(resultWithBaseBreakdown());
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(0),
                "[{\"dimension\":\"CORRECTNESS\",\"weight\":60,\"contribution\":0},"
                        + "{\"dimension\":\"STYLE\",\"weight\":40,\"contribution\":0}]")));

        assertThat(review().result().experienceBreakdown().rows())
                .containsExactly(new ExperienceBreakdownResponse.Row("base", new BigDecimal("70.00")));
    }

    @Test
    void aReviewThatSplitsTheExperienceKeepsTheAccountingFields() {
        AttemptResultResponse base = resultWithBaseBreakdown();
        AttemptLiquidationConfirmationResponse settlement = new AttemptLiquidationConfirmationResponse(
                UUID.randomUUID(), UUID.randomUUID(), Instant.parse("2026-11-03T11:00:00Z"));
        AttemptLiquidationRejectionResponse rejection = new AttemptLiquidationRejectionResponse(
                UUID.randomUUID(), UUID.randomUUID(), "INVALID_PAYLOAD", List.of("payload.coins"),
                Instant.parse("2026-11-03T10:00:00Z"));
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(withAccountingFields(base, 45, true, settlement, rejection));
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(
                Optional.of(detail(items(0), "[{\"dimension\":\"CORRECTNESS\",\"weight\":100,\"contribution\":100}]")));

        AttemptResultResponse result = review().result();

        assertThat(result.experienceBreakdown().rows().get(0).rowId()).isEqualTo("dimension-CORRECTNESS");
        assertThat(result.timeLimitMinutes()).isEqualTo(45);
        assertThat(result.lifeAtStake()).isTrue();
        assertThat(result.accountingSettlement()).isEqualTo(settlement);
        assertThat(result.accountingRejection()).isEqualTo(rejection);
    }

    @Test
    void aReviewKeepsTheAccountingFieldsWhenItDoesNotRewriteTheResult() {
        AttemptResultResponse base = withAccountingFields(result(CORRECTION, new BigDecimal("85.00")), null, false,
                null, null);
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(base);
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(detail(items(1))));

        AttemptResultResponse result = review().result();

        assertThat(result.timeLimitMinutes()).isNull();
        assertThat(result.lifeAtStake()).isFalse();
        assertThat(result.accountingSettlement()).isNull();
        assertThat(result.accountingRejection()).isNull();
    }

    private static AttemptResultResponse withAccountingFields(AttemptResultResponse base, Integer timer,
            boolean lifeAtStake, AttemptLiquidationConfirmationResponse settlement,
            AttemptLiquidationRejectionResponse rejection) {
        return new AttemptResultResponse(base.attemptId(), base.challengeId(), base.studentId(), base.courseId(),
                base.attemptNumber(), base.category(), base.status(), base.startedAt(), base.submittedAt(),
                base.completedAt(), base.resolutionDurationSeconds(), base.score(), base.verdict(), base.coins(),
                base.experience(), base.maxExperience(), base.approvalThreshold(), base.maxScore(),
                base.thresholdInclusive(), base.requiredMinimumsMet(), base.closureReason(),
                base.correctionDeadline(), base.correctionId(), base.countedScore(), base.nodeId(),
                base.rectification(), base.criteria(), base.experienceBreakdown(), base.streaks(),
                base.reservedItems(), base.consumedItemIds(), base.provisioningPhase(), timer, lifeAtStake, settlement,
                rejection, null, null, null);
    }

    @Test
    void aReviewKeepsBaseWhenDimensionsCannotBeAssociatedWithExperience() {
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(resultWithBaseBreakdown());
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(0),
                "[{\"dimension\":\"CORRECTNESS\",\"weight\":100}]")));

        assertThat(review().result().experienceBreakdown().rows())
                .containsExactly(new ExperienceBreakdownResponse.Row("base", new BigDecimal("70.00")));
    }

    @Test
    void aReviewDoesNotReplaceAnExistingCriterionBreakdown() {
        AttemptResultResponse base = resultWithBaseBreakdown();
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false)).thenReturn(
                new AttemptResultResponse(base.attemptId(), base.challengeId(), base.studentId(), base.courseId(),
                        base.attemptNumber(), base.category(), base.status(), base.startedAt(), base.submittedAt(),
                        base.completedAt(), base.resolutionDurationSeconds(), base.score(), base.verdict(), base.coins(),
                        base.experience(), base.maxExperience(), base.approvalThreshold(), base.maxScore(),
                        base.thresholdInclusive(), base.requiredMinimumsMet(), base.closureReason(),
                        base.correctionDeadline(), base.correctionId(), base.countedScore(), base.nodeId(),
                        base.rectification(), List.of(new AttemptCriterionResponse("correctness", "Correctness", null,
                                null, new BigDecimal("100"), new BigDecimal("100"), false, null, null,
                                new BigDecimal("80"), new BigDecimal("80"), null, null, null)),
                        new ExperienceBreakdownResponse(74,
                                List.of(new ExperienceBreakdownResponse.Row("criterion-correctness",
                                        new BigDecimal("70.00"))), base.experienceBreakdown().modifiers()), base.streaks(),
                        List.of(), List.of(), null, null, false, null, null, null, null, null));
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(0),
                "[{\"dimension\":\"CORRECTNESS\",\"weight\":100,\"contribution\":100}]")));

        assertThat(review().result().experienceBreakdown().rows().get(0).rowId())
                .isEqualTo("criterion-correctness");
    }

    @Test
    void aReviewNeverReadsTheLatestSummary() {
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(1))));

        review();

        verify(corrections, never()).findSummary(any(), any());
    }

    @Test
    void aReviewOfAnUnavailableTema05KeepsTheAcademicResult() {
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenThrow(new IllegalStateException("bad"));

        AttemptReviewResponse review = review();

        assertThat(review.feedbackState()).isEqualTo(FeedbackState.TEMPORARILY_UNAVAILABLE);
        assertThat(review.correction()).isNull();
        assertThat(review.result().verdict()).isEqualTo(AcademicResultStatus.PASSED);
    }

    @Test
    void aReviewOfAMissingCorrectionIsTemporarilyUnavailable() {
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.empty());

        assertThat(review().feedbackState()).isEqualTo(FeedbackState.TEMPORARILY_UNAVAILABLE);
    }

    @Test
    void aReviewOfAHiddenResultIsWithheld() {
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false)).thenReturn(result(null, null));

        AttemptReviewResponse review = review();

        assertThat(review.feedbackState()).isEqualTo(FeedbackState.WITHHELD_BY_POLICY);
        assertThat(review.correction()).isNull();
    }

    @Test
    void aReviewWithoutFindingsHasAnEmptyList() {
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(null)));

        assertThat(review().correction().feedbackItems()).isEmpty();
    }

    // --- Access ----------------------------------------------------------------------------------

    @Test
    void anUnknownAttemptIsNotFound() {
        UUID unknown = UUID.randomUUID();
        when(attempts.findById(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> query.summary(unknown, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, LANGUAGE))
                .isInstanceOf(AttemptNotFoundException.class);
        verifyNoInteractions(corrections);
    }

    @Test
    void aDeniedResultReadNeverAsksTema05() {
        UUID other = UUID.randomUUID();
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, other, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenThrow(new AttemptOwnershipException());

        assertThatThrownBy(() -> query.review(ATTEMPT_ID, other, TestOrganizations.TEST_ORGANIZATION, true, false, LANGUAGE))
                .isInstanceOf(AttemptOwnershipException.class);
        verifyNoInteractions(corrections);
    }

    @Test
    void aProfessorReadIsAccessCheckedAsAProfessor() {
        UUID professor = UUID.randomUUID();
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, professor, TestOrganizations.TEST_ORGANIZATION, false, true))
                .thenReturn(result(CORRECTION, new BigDecimal("70.00")));
        when(corrections.findById(ATTEMPT_ID, CORRECTION, null, TestOrganizations.TEST_ORGANIZATION)).thenReturn(Optional.of(detail(items(1))));

        AttemptReviewResponse review = query.review(ATTEMPT_ID, professor, TestOrganizations.TEST_ORGANIZATION, false, true, null);

        assertThat(review.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(review.result().score()).isEqualByComparingTo("70.00");
    }

    @Test
    void reviewOverlaysDeterministicTextsByAcceptLanguageAndPreservesNonDeterministic() throws Exception {
        AttemptResultResponse base = result(CORRECTION, new BigDecimal("85.00"));
        List<AttemptCriterionResponse> storedCriteria = List.of(
                new AttemptCriterionResponse("unit_tests", "Stored label", "Stored desc",
                        CriterionSource.DETERMINISTIC, new BigDecimal("50"), new BigDecimal("50"),
                        false, null, null, new BigDecimal("90"), new BigDecimal("45"),
                        "Stored det feedback", "Stored det guidance", null),
                new AttemptCriterionResponse("llm_clarity", "LLM label", "LLM desc",
                        CriterionSource.NON_DETERMINISTIC, new BigDecimal("50"), new BigDecimal("50"),
                        false, null, null, new BigDecimal("80"), new BigDecimal("40"),
                        "Texto LLM", "Criterio LLM guardado", "es"));
        AttemptResultResponse withCriteria = new AttemptResultResponse(base.attemptId(), base.challengeId(),
                base.studentId(), base.courseId(), base.attemptNumber(), base.category(), base.status(),
                base.startedAt(), base.submittedAt(), base.completedAt(), base.resolutionDurationSeconds(),
                base.score(), base.verdict(), base.coins(), base.experience(), base.maxExperience(),
                base.approvalThreshold(), base.maxScore(), base.thresholdInclusive(), base.requiredMinimumsMet(),
                base.closureReason(), base.correctionDeadline(), base.correctionId(), base.countedScore(),
                base.nodeId(), base.rectification(), storedCriteria, base.experienceBreakdown(), base.streaks(),
                base.reservedItems(), base.consumedItemIds(), base.provisioningPhase(), base.timeLimitMinutes(),
                base.lifeAtStake(), base.accountingSettlement(), base.accountingRejection(),
                base.rewardsSuppressionReason(), null, null);
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(withCriteria);

        ObjectMapper mapper = new ObjectMapper();
        for (String lang : List.of("es", "en", "pt")) {
            PracticalCorrectionDetailResponse localizedDetail = new PracticalCorrectionDetailResponse(
                    CORRECTION, ATTEMPT_ID.toString(), "COMPLETED", "PASSED", new BigDecimal("90"), null,
                    List.of("ok"), items(1), mapper.readTree("[]"), mapper.readTree("{\"mode\":\"preset\"}"),
                    "abc123", Instant.parse("2026-09-25T10:00:00Z"),
                    mapper.readTree("""
                            {"items":[{"item_id":"unit_tests","label":"Label %s",
                            "description":"Desc %s","scoring_guidance":"Guidance %s"}]}
                            """.formatted(lang, lang, lang)));
            when(corrections.findById(ATTEMPT_ID, CORRECTION, lang, TestOrganizations.TEST_ORGANIZATION))
                    .thenReturn(Optional.of(localizedDetail));

            AttemptReviewResponse review = query.review(
                    ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, lang);

            AttemptCriterionResponse det = review.result().criteria().get(0);
            assertThat(det.label()).isEqualTo("Label " + lang);
            assertThat(det.description()).isEqualTo("Desc " + lang);
            assertThat(det.scoringGuidance()).isEqualTo("Guidance " + lang);
            assertThat(det.feedbackLanguage()).isNull();

            AttemptCriterionResponse nonDet = review.result().criteria().get(1);
            assertThat(nonDet.label()).isEqualTo("LLM label");
            assertThat(nonDet.description()).isEqualTo("LLM desc");
            assertThat(nonDet.scoringGuidance()).isEqualTo("Criterio LLM guardado");
            assertThat(nonDet.feedbackLanguage()).isEqualTo("es");
        }
    }

    @Test
    void reviewRetainsStoredDeterministicTextsWhenPracticalUnavailable() {
        AttemptResultResponse base = result(CORRECTION, new BigDecimal("85.00"));
        AttemptCriterionResponse deterministic = new AttemptCriterionResponse(
                "unit_tests", "Stored label", "Stored desc", CriterionSource.DETERMINISTIC,
                new BigDecimal("100"), new BigDecimal("100"), false, null, null,
                new BigDecimal("85"), new BigDecimal("85"), "Stored feedback", "Stored guidance", null);
        AttemptResultResponse withCriteria = new AttemptResultResponse(base.attemptId(), base.challengeId(),
                base.studentId(), base.courseId(), base.attemptNumber(), base.category(), base.status(),
                base.startedAt(), base.submittedAt(), base.completedAt(), base.resolutionDurationSeconds(),
                base.score(), base.verdict(), base.coins(), base.experience(), base.maxExperience(),
                base.approvalThreshold(), base.maxScore(), base.thresholdInclusive(), base.requiredMinimumsMet(),
                base.closureReason(), base.correctionDeadline(), base.correctionId(), base.countedScore(),
                base.nodeId(), base.rectification(), List.of(deterministic), base.experienceBreakdown(),
                base.streaks(), base.reservedItems(), base.consumedItemIds(), base.provisioningPhase(),
                base.timeLimitMinutes(), base.lifeAtStake(), base.accountingSettlement(),
                base.accountingRejection(), base.rewardsSuppressionReason(), null, null);
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(withCriteria);
        when(corrections.findById(ATTEMPT_ID, CORRECTION, "pt", TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new ResourceAccessException("timeout"));

        AttemptReviewResponse review = query.review(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, "pt");

        assertThat(review.feedbackState()).isEqualTo(FeedbackState.TEMPORARILY_UNAVAILABLE);
        AttemptCriterionResponse kept = review.result().criteria().get(0);
        assertThat(kept.label()).isEqualTo("Stored label");
        assertThat(kept.description()).isEqualTo("Stored desc");
        assertThat(kept.scoringGuidance()).isEqualTo("Stored guidance");
    }

    @Test
    void summaryOverlaysDeterministicTextsWhenLatestSummarySucceedsAndFallsBackWhenDetailUnavailable()
            throws Exception {
        AttemptResultResponse base = result(CORRECTION, new BigDecimal("85.00"));
        List<AttemptCriterionResponse> storedCriteria = List.of(
                new AttemptCriterionResponse("unit_tests", "Stored label", "Stored desc",
                        CriterionSource.DETERMINISTIC, new BigDecimal("50"), new BigDecimal("50"),
                        false, null, null, new BigDecimal("90"), new BigDecimal("45"),
                        "Stored det feedback", "Stored det guidance", null),
                new AttemptCriterionResponse("llm_clarity", "LLM label", "LLM desc",
                        CriterionSource.NON_DETERMINISTIC, new BigDecimal("50"), new BigDecimal("50"),
                        false, null, null, new BigDecimal("80"), new BigDecimal("40"),
                        "Texto LLM", "Criterio LLM guardado", "es"));
        AttemptResultResponse withCriteria = new AttemptResultResponse(base.attemptId(), base.challengeId(),
                base.studentId(), base.courseId(), base.attemptNumber(), base.category(), base.status(),
                base.startedAt(), base.submittedAt(), base.completedAt(), base.resolutionDurationSeconds(),
                base.score(), base.verdict(), base.coins(), base.experience(), base.maxExperience(),
                base.approvalThreshold(), base.maxScore(), base.thresholdInclusive(), base.requiredMinimumsMet(),
                base.closureReason(), base.correctionDeadline(), base.correctionId(), base.countedScore(),
                base.nodeId(), base.rectification(), storedCriteria, base.experienceBreakdown(), base.streaks(),
                base.reservedItems(), base.consumedItemIds(), base.provisioningPhase(), base.timeLimitMinutes(),
                base.lifeAtStake(), base.accountingSettlement(), base.accountingRejection(),
                base.rewardsSuppressionReason(), null, null);
        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(withCriteria);
        when(corrections.findSummary(ATTEMPT_ID, "pt", TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(new PracticalCorrectionSummaryResponse(CORRECTION, items(2))));

        ObjectMapper mapper = new ObjectMapper();
        PracticalCorrectionDetailResponse localizedDetail = new PracticalCorrectionDetailResponse(
                CORRECTION, ATTEMPT_ID.toString(), "COMPLETED", "PASSED", new BigDecimal("90"), null,
                List.of("ok"), items(2), mapper.readTree("[]"), mapper.readTree("{\"mode\":\"preset\"}"),
                "abc123", Instant.parse("2026-09-25T10:00:00Z"),
                mapper.readTree("""
                        {"items":[{"item_id":"unit_tests","label":"Etiqueta pt",
                        "description":"Descricao pt","scoring_guidance":"Orientacao pt"}]}
                        """));
        when(corrections.findById(ATTEMPT_ID, CORRECTION, "pt", TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(localizedDetail));

        AttemptFeedbackSummaryResponse summary = query.summary(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, "pt");

        assertThat(summary.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(summary.summaryItems()).hasSize(2);
        AttemptCriterionResponse det = summary.result().criteria().get(0);
        assertThat(det.label()).isEqualTo("Etiqueta pt");
        assertThat(det.description()).isEqualTo("Descricao pt");
        assertThat(det.scoringGuidance()).isEqualTo("Orientacao pt");
        assertThat(summary.result().criteria().get(1).scoringGuidance()).isEqualTo("Criterio LLM guardado");

        when(corrections.findById(ATTEMPT_ID, CORRECTION, "pt", TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new ResourceAccessException("timeout"));

        AttemptFeedbackSummaryResponse fallback = query.summary(
                ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false, "pt");

        assertThat(fallback.feedbackState()).isEqualTo(FeedbackState.AVAILABLE);
        assertThat(fallback.summaryItems()).hasSize(2);
        assertThat(fallback.result().criteria().get(0).label()).isEqualTo("Stored label");
        assertThat(fallback.result().criteria().get(0).scoringGuidance()).isEqualTo("Stored det guidance");
    }

    @Test
    void aReviewPrefersAppliedDimensionRectificationOverRemoteCorrectionDimensions() {
        AttemptResultResponse base = resultWithBaseBreakdown();
        var correctness = new AttemptRectifiedCriterionResponse("CORRECTNESS", "Correctness", null, null,
                new BigDecimal("80"), new BigDecimal("80"), false, null, null,
                new BigDecimal("49"), new BigDecimal("39.20"), null, null, null, "DIMENSION", Boolean.FALSE);
        var style = new AttemptRectifiedCriterionResponse("STYLE", "Style", null, null,
                new BigDecimal("20"), new BigDecimal("20"), false, null, null,
                new BigDecimal("100"), BigDecimal.ZERO, null, null, null, "DIMENSION", Boolean.TRUE);
        var rectification = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("39.20"), Instant.parse("2026-10-20T10:00:00Z"),
                List.of(correctness, style), "APPLIED");
        AttemptResultResponse rectified = new AttemptResultResponse(base.attemptId(), base.challengeId(),
                base.studentId(), base.courseId(), base.attemptNumber(), base.category(), base.status(),
                base.startedAt(), base.submittedAt(), base.completedAt(), base.resolutionDurationSeconds(),
                new BigDecimal("39.20"), base.verdict(), base.coins(), base.experience(), base.maxExperience(),
                base.approvalThreshold(), base.maxScore(), base.thresholdInclusive(), base.requiredMinimumsMet(),
                base.closureReason(), base.correctionDeadline(), base.correctionId(), new BigDecimal("39.20"),
                base.nodeId(), rectification, base.criteria(), base.experienceBreakdown(), base.streaks(),
                base.reservedItems(), base.consumedItemIds(), base.provisioningPhase(), base.timeLimitMinutes(),
                base.lifeAtStake(), base.accountingSettlement(), base.accountingRejection(),
                base.rewardsSuppressionReason(), null, null);

        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(rectified);
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(detail(items(0),
                        "[{\"dimension\":\"CORRECTNESS\",\"weight\":80,\"contribution\":60},"
                                + "{\"dimension\":\"STYLE\",\"weight\":20,\"contribution\":20}]")));

        AttemptResultResponse reviewed = review().result();

        assertThat(reviewed.criteria()).isEmpty();
        assertThat(reviewed.rectification().criteria()).hasSize(2);
        assertThat(reviewed.rectification().criteria().get(1).capped()).isTrue();
        assertThat(reviewed.experienceBreakdown().rows()).containsExactly(
                new ExperienceBreakdownResponse.Row("dimension-CORRECTNESS", new BigDecimal("70.00")),
                new ExperienceBreakdownResponse.Row("dimension-STYLE", new BigDecimal("0.00")));
    }

    @Test
    void aReviewWithZeroSumRectifiedDimensionsDoesNotFallBackToRemoteDimensions() {
        AttemptResultResponse base = resultWithBaseBreakdown();
        var correctness = new AttemptRectifiedCriterionResponse("CORRECTNESS", "Correctness", null, null,
                new BigDecimal("80"), new BigDecimal("80"), false, null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, "DIMENSION", Boolean.FALSE);
        var style = new AttemptRectifiedCriterionResponse("STYLE", "Style", null, null,
                new BigDecimal("20"), new BigDecimal("20"), false, null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, null, null, null, "DIMENSION", Boolean.TRUE);
        var rectification = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, BigDecimal.ZERO, Instant.parse("2026-10-20T10:00:00Z"),
                List.of(correctness, style), "APPLIED");
        AttemptResultResponse rectified = withRectification(base, rectification);

        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(rectified);
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(detail(items(0),
                        "[{\"dimension\":\"CORRECTNESS\",\"weight\":80,\"contribution\":60},"
                                + "{\"dimension\":\"STYLE\",\"weight\":20,\"contribution\":20}]")));

        AttemptResultResponse reviewed = review().result();

        assertThat(reviewed.experienceBreakdown().rows())
                .containsExactly(new ExperienceBreakdownResponse.Row("base", new BigDecimal("70.00")));
    }

    @Test
    void aReviewWithRectifiedCriteriaDoesNotFallBackToRemoteDimensions() {
        AttemptResultResponse base = resultWithBaseBreakdown();
        var criterion = new AttemptRectifiedCriterionResponse("c1", "Tests", null, CriterionSource.DETERMINISTIC,
                new BigDecimal("100"), new BigDecimal("100"), false, null, null,
                new BigDecimal("80"), new BigDecimal("80.00"), null, null, null, "CRITERION", null);
        var rectification = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("80.00"), Instant.parse("2026-10-20T10:00:00Z"),
                List.of(criterion), "APPLIED");
        AttemptResultResponse rectified = withRectification(base, rectification);

        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(rectified);
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(detail(items(0),
                        "[{\"dimension\":\"CORRECTNESS\",\"weight\":100,\"contribution\":100}]")));

        AttemptResultResponse reviewed = review().result();

        assertThat(reviewed.experienceBreakdown().rows())
                .containsExactly(new ExperienceBreakdownResponse.Row("base", new BigDecimal("70.00")));
    }

    @Test
    void aReviewUsesAllRectifiedDimensionContributionsIncludingNotApplicableOrZeroWeight() {
        AttemptResultResponse base = resultWithBaseBreakdown();
        var correctness = new AttemptRectifiedCriterionResponse("CORRECTNESS", "Correctness", null, null,
                new BigDecimal("80"), new BigDecimal("80"), false, null, null,
                new BigDecimal("50"), new BigDecimal("40.00"), null, null, null, "DIMENSION", Boolean.FALSE);
        var custom = new AttemptRectifiedCriterionResponse("CUSTOM_CRITERIA", "Custom", null, null,
                BigDecimal.ZERO, BigDecimal.ZERO, true, null, null,
                new BigDecimal("100"), new BigDecimal("10.00"), null, null, null, "DIMENSION", Boolean.FALSE);
        var rectification = new AttemptRectificationSummaryResponse(
                2, "PRACTICAL", 2, new BigDecimal("50.00"), Instant.parse("2026-10-20T10:00:00Z"),
                List.of(correctness, custom), "APPLIED");
        AttemptResultResponse rectified = withRectification(base, rectification);

        when(results.getResult(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION, true, false))
                .thenReturn(rectified);
        when(corrections.findById(ATTEMPT_ID, CORRECTION, LANGUAGE, TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(Optional.of(detail(items(0), "[]")));

        AttemptResultResponse reviewed = review().result();

        assertThat(reviewed.experienceBreakdown().rows()).containsExactly(
                new ExperienceBreakdownResponse.Row("dimension-CORRECTNESS", new BigDecimal("56.00")),
                new ExperienceBreakdownResponse.Row("dimension-CUSTOM_CRITERIA", new BigDecimal("14.00")));
    }

    private static AttemptResultResponse withRectification(
            AttemptResultResponse base, AttemptRectificationSummaryResponse rectification) {
        return new AttemptResultResponse(base.attemptId(), base.challengeId(),
                base.studentId(), base.courseId(), base.attemptNumber(), base.category(), base.status(),
                base.startedAt(), base.submittedAt(), base.completedAt(), base.resolutionDurationSeconds(),
                base.score(), base.verdict(), base.coins(), base.experience(), base.maxExperience(),
                base.approvalThreshold(), base.maxScore(), base.thresholdInclusive(), base.requiredMinimumsMet(),
                base.closureReason(), base.correctionDeadline(), base.correctionId(), base.countedScore(),
                base.nodeId(), rectification, base.criteria(), base.experienceBreakdown(), base.streaks(),
                base.reservedItems(), base.consumedItemIds(), base.provisioningPhase(), base.timeLimitMinutes(),
                base.lifeAtStake(), base.accountingSettlement(), base.accountingRejection(),
                base.rewardsSuppressionReason(), null, null);
    }
}

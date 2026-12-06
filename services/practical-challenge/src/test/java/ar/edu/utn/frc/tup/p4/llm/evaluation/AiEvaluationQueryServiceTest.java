package ar.edu.utn.frc.tup.p4.llm.evaluation;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.LlmCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.llm.score.LlmEffectiveResultReader;
import ar.edu.utn.frc.tup.p4.llm.score.LlmScorePayloadValidator;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiEvaluationQueryServiceTest {
    private static final String ATTEMPT = "20000000-0000-4000-8000-000000000002";
    private static final String COHORT = "20000000-0000-4000-8000-000000000003";
    private static final String OWNER = "20000000-0000-4000-8000-000000000004";
    private static final Instant EVALUATED = Instant.parse("2026-10-20T20:52:45Z");
    private final CorrectionQueryService attempts = mock(CorrectionQueryService.class);
    private final LlmEffectiveResultReader results = mock(LlmEffectiveResultReader.class);
    private static final Instant NOW = Instant.parse("2026-10-20T21:52:45Z");
    private static final Duration PENDING_TIMEOUT = Duration.ofHours(24);
    private static final Duration UNDER_REVIEW_TIMEOUT = Duration.ofHours(25);
    private final AiEvaluationQueryService service = new AiEvaluationQueryService(
            attempts, results, new ObjectMapper(), new LlmScorePayloadValidator(),
            new AiEvaluationProperties(PENDING_TIMEOUT, UNDER_REVIEW_TIMEOUT), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void ownedAttempt() {
        var attempt = AttemptEntity.builder().id(ATTEMPT).studentId(OWNER).courseCohortId(COHORT).build();
        when(attempts.authorizedAttempt(ATTEMPT, OWNER, true, false)).thenReturn(attempt);
    }

    @Test
    void checksOwnershipBeforeReadingStoredResults() {
        when(attempts.authorizedAttempt(ATTEMPT, "stranger", true, false))
                .thenThrow(new AttemptNotFoundException(ATTEMPT));
        assertThatThrownBy(() -> service.find(ATTEMPT, "stranger", true)).isInstanceOf(AttemptNotFoundException.class);
        verifyNoInteractions(results);
    }

    @Test
    void anAssignedProfessorReadsTheEvaluationOfTheirStudentWithoutTheOwnerRestriction() {
        var attempt = AttemptEntity.builder().id(ATTEMPT).studentId(OWNER).courseCohortId(COHORT).build();
        when(attempts.authorizedAttempt(ATTEMPT, "teacher", false, false)).thenReturn(attempt);
        stored(payload(0), LlmCorrectionStatus.DONE, 0.0, EVALUATED);

        assertThat(service.find(ATTEMPT, "teacher", false).orElseThrow().score()).isZero();
        verify(attempts).authorizedAttempt(ATTEMPT, "teacher", false, false);
    }

    @Test
    void aProfessorOfAnotherCourseIsRefusedBeforeAnyStoredResultIsRead() {
        when(attempts.authorizedAttempt(ATTEMPT, "outsider", false, false))
                .thenThrow(new ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException());
        assertThatThrownBy(() -> service.find(ATTEMPT, "outsider", false)).isInstanceOf(
                ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException.class);
        verifyNoInteractions(results);
    }

    @Test
    void keepsAnUnpublishedResultDistinctFromZero() {
        when(results.find(ATTEMPT)).thenReturn(Optional.empty());
        assertThat(service.find(ATTEMPT, OWNER, true)).isEmpty();
        stored(payload(0), LlmCorrectionStatus.DONE, 0.0, EVALUATED);
        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().score()).isZero();
    }

    @Test
    void anErrorResultAnswersNotEvaluatedWithItsReasonInsteadOfAnEmptyBody() {
        stored("{}", LlmCorrectionStatus.ERROR, null, EVALUATED);

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("NOT_EVALUATED");
        assertThat(response.notEvaluatedReason()).isEqualTo("EVALUATION_FAILED");
        assertThat(response.score()).isNull();
        assertThat(response.dimensions()).isEmpty();
    }

    @Test
    void anAttemptThatDidNotAllowTheAiAnswersNotEvaluatedWhenThereIsNoResult() {
        var attempt = AttemptEntity.builder().id(ATTEMPT).studentId(OWNER).courseCohortId(COHORT)
                .llmAllowed(false).build();
        when(attempts.authorizedAttempt(ATTEMPT, OWNER, true, false)).thenReturn(attempt);
        when(results.find(ATTEMPT)).thenReturn(Optional.empty());

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("NOT_EVALUATED");
        assertThat(response.notEvaluatedReason()).isEqualTo("AI_NOT_ALLOWED");
    }

    @Test
    void aMissingResultOfAnAttemptThatAllowedTheAiStaysEmptyBecauseTheCloseWasLost() {
        when(results.find(ATTEMPT)).thenReturn(Optional.empty());

        assertThat(service.find(ATTEMPT, OWNER, true)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = LlmCorrectionStatus.class, names = {"PENDING", "IN_PROGRESS"})
    void aPendingResultThatOutlivedTheTimeoutAnswersNotEvaluated(LlmCorrectionStatus status) {
        stored("{}", status, null, NOW.minus(PENDING_TIMEOUT).minusSeconds(1));

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("NOT_EVALUATED");
        assertThat(response.notEvaluatedReason()).isEqualTo("EVALUATION_TIMED_OUT");
    }

    @Test
    void aHeldResultAnswersUnderReviewWithoutGradeWhileItIsWithinTheTimeout() {
        stored("{\"review_due_at\":\"2026-01-01T00:00:00Z\"}", LlmCorrectionStatus.UNDER_REVIEW, null,
                NOW.minus(PENDING_TIMEOUT).minusSeconds(3600));

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("UNDER_REVIEW");
        assertThat(response.score()).isNull();
        assertThat(response.dimensions()).isEmpty();
        assertThat(response.rubricVersionId()).isNull();
        assertThat(response.evaluatedAt()).isNull();
        assertThat(response.notEvaluatedReason()).isNull();
    }

    @Test
    void aHeldResultThatOutlivedItsTimeoutAnswersNoAiGradeInsteadOfUnderReviewForever() {
        stored("{\"review_due_at\":\"2026-01-01T00:00:00Z\"}", LlmCorrectionStatus.UNDER_REVIEW, null,
                NOW.minus(UNDER_REVIEW_TIMEOUT).minusSeconds(1));

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("NOT_EVALUATED");
        assertThat(response.notEvaluatedReason()).isEqualTo("EVALUATION_TIMED_OUT");
        assertThat(response.score()).isNull();
    }

    @Test
    void aReviewDeadlineAfterTheConfiguredTimeoutKeepsTheGradeHeld() {
        String due = NOW.plusSeconds(3600).toString();
        stored("{\"review_due_at\":\"" + due + "\"}", LlmCorrectionStatus.UNDER_REVIEW, null,
                NOW.minus(UNDER_REVIEW_TIMEOUT).minusSeconds(1));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().status()).isEqualTo("UNDER_REVIEW");
    }

    @Test
    void aReviewDeadlineAndItsReleaseGraceEventuallyExpire() {
        String due = NOW.minus(UNDER_REVIEW_TIMEOUT).minusSeconds(1).toString();
        stored("{\"review_due_at\":\"" + due + "\"}", LlmCorrectionStatus.UNDER_REVIEW, null,
                NOW.minus(UNDER_REVIEW_TIMEOUT).minusSeconds(3600));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().notEvaluatedReason())
                .isEqualTo("EVALUATION_TIMED_OUT");
    }

    @Test
    void anUnreadableReviewDeadlineFallsBackToTheConfiguredTimeout() {
        stored("{\"review_due_at\":\"invalid\"}", LlmCorrectionStatus.UNDER_REVIEW, null,
                NOW.minus(UNDER_REVIEW_TIMEOUT).minusSeconds(1));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().notEvaluatedReason())
                .isEqualTo("EVALUATION_TIMED_OUT");
    }

    @Test
    void aHeldResultExactlyAtItsTimeoutStillReadsUnderReview() {
        stored("{}", LlmCorrectionStatus.UNDER_REVIEW, null, NOW.minus(UNDER_REVIEW_TIMEOUT));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().status()).isEqualTo("UNDER_REVIEW");
    }

    @Test
    void aHeldResultWithoutAnyTimestampNeverTimesOut() {
        when(results.find(ATTEMPT)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.UNDER_REVIEW).message("{}").build()));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().status()).isEqualTo("UNDER_REVIEW");
    }

    @Test
    void aHeldResultCountsFromItsCreationWhenItHasNoResponseTime() {
        when(results.find(ATTEMPT)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.UNDER_REVIEW).message("{}")
                .creationDatetime(NOW.minus(UNDER_REVIEW_TIMEOUT).minusSeconds(1)).build()));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().notEvaluatedReason())
                .isEqualTo("EVALUATION_TIMED_OUT");
    }

    @Test
    void aPendingResultExactlyAtTheTimeoutStillWaits() {
        stored("{}", LlmCorrectionStatus.PENDING, null, NOW.minus(PENDING_TIMEOUT));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().status()).isEqualTo("PENDING");
    }

    @Test
    void aPendingResultCountsFromItsCreationWhenItHasNoResponseTime() {
        when(results.find(ATTEMPT)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.PENDING).message("{}")
                .creationDatetime(NOW.minus(PENDING_TIMEOUT).minusSeconds(1)).build()));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().notEvaluatedReason())
                .isEqualTo("EVALUATION_TIMED_OUT");
    }

    @Test
    void aPendingResultWithoutAnyTimestampNeverTimesOut() {
        when(results.find(ATTEMPT)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(LlmCorrectionStatus.PENDING).message("{}").build()));

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().status()).isEqualTo("PENDING");
    }

    @Test
    void theTimeoutMustBePositive() {
        assertThatThrownBy(() -> new AiEvaluationProperties(Duration.ZERO, UNDER_REVIEW_TIMEOUT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AiEvaluationProperties(null, UNDER_REVIEW_TIMEOUT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AiEvaluationProperties(PENDING_TIMEOUT, Duration.ofHours(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AiEvaluationProperties(PENDING_TIMEOUT, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void notEvaluatedAnswersWithItsReason() {
        stored("{\"reason\":\"NO_CHAT\"}", LlmCorrectionStatus.NOT_EVALUATED, null, EVALUATED);

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("NOT_EVALUATED");
        assertThat(response.notEvaluatedReason()).isEqualTo("NO_CHAT");
        assertThat(response.score()).isNull();
        assertThat(response.rubricVersionId()).isNull();
        assertThat(response.evaluatedAt()).isNull();
        assertThat(response.dimensions()).isEmpty();
        assertThat(response.attemptId()).hasToString(ATTEMPT);
    }

    @Test
    void notEvaluatedWithAnUnreadableMessageHasNoReason() {
        stored("not json", LlmCorrectionStatus.NOT_EVALUATED, null, EVALUATED);

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().notEvaluatedReason()).isNull();
    }

    @ParameterizedTest
    @EnumSource(value = LlmCorrectionStatus.class, names = {"PENDING", "IN_PROGRESS"})
    void pendingAnswersPending(LlmCorrectionStatus status) {
        stored("{}", status, null, EVALUATED);

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.notEvaluatedReason()).isNull();
        assertThat(response.score()).isNull();
    }

    @Test
    void aGradedResultIsDone() {
        stored(payload(5), LlmCorrectionStatus.DONE, 5.0, EVALUATED);

        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().status()).isEqualTo("DONE");
    }

    @Test
    void projectsOnlyPublishedScoresAndJustificationsWithoutInventingMetadata() throws Exception {
        stored(payload(5), LlmCorrectionStatus.DONE, 5.0, EVALUATED);
        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();
        assertThat(response.score()).isEqualTo(5);
        assertThat(response.evaluatedAt()).isEqualTo(EVALUATED);
        assertThat(response.currentScore()).isNull();
        assertThat(response.dimensions()).singleElement().satisfies(dimension -> {
            assertThat(dimension.key()).isEqualTo("custom_criterion");
            assertThat(dimension.label()).isEqualTo("custom_criterion");
            assertThat(dimension.weight()).isNull();
            assertThat(dimension.score()).isEqualTo(5);
            assertThat(dimension.justification()).isEqualTo("Please explain your own reasoning.");
        });
        String json = JsonMapper.builder().build().writeValueAsString(response);
        assertThat(json).contains("attempt_id", "course_cohort_id", "rubric_version_id", "rubric_kind", "evaluated_at",
                "current_score").doesNotContain("attemptId", "rubricKind", "learner_id", "evaluator", "provider",
                        "model", "transcript", "confidence", "effective_prompt", "anchors", "hidden");
    }

    @Test
    void acceptsMissingJustificationsAndInstitutionalDimensions() throws Exception {
        String payload = payload(5).replace("\"MODULAR_CUSTOM\"", "\"DEFAULT_INSTITUTIONAL\"")
                .replace("\"custom_criterion\":5", "\"autonomy\":5,\"clarity\":5,\"progression\":5,\"compliance\":5,\"efficiency\":5");
        var node = (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper().readTree(payload);
        node.remove("justifications");
        stored(node.toString(), LlmCorrectionStatus.DONE, 5.0, EVALUATED);
        assertThat(service.find(ATTEMPT, OWNER, true).orElseThrow().dimensions()).hasSize(5)
                .allSatisfy(dimension -> assertThat(dimension.justification()).isNull());
    }

    @Test
    void exposesTheInstitutionalRubricKindWithItsFiveKeysInStoredOrder() {
        String payload = payload(80).replace("\"MODULAR_CUSTOM\"", "\"DEFAULT_INSTITUTIONAL\"")
                .replace("\"dimensions\":{\"custom_criterion\":80}",
                        "\"dimensions\":{\"clarity\":80,\"autonomy\":70,\"compliance\":60,\"efficiency\":50,\"progression\":40}")
                .replace("\"justifications\":{\"custom_criterion\":\"Please explain your own reasoning.\"}",
                        "\"justifications\":{\"clarity\":\"J-clarity\",\"autonomy\":\"J-autonomy\"}");
        stored(payload, LlmCorrectionStatus.DONE, 80.0, EVALUATED);

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.rubricKind()).isEqualTo("DEFAULT_INSTITUTIONAL");
        assertThat(response.dimensions()).extracting(AiEvaluationResponse.Dimension::key)
                .containsExactly("clarity", "autonomy", "compliance", "efficiency", "progression");
        assertThat(response.dimensions()).extracting(AiEvaluationResponse.Dimension::score)
                .containsExactly(80, 70, 60, 50, 40);
        assertThat(response.dimensions()).extracting(AiEvaluationResponse.Dimension::justification)
                .containsExactly("J-clarity", "J-autonomy", null, null, null);
    }

    @Test
    void exposesTheModularRubricKindWithFreeKeysEvenWhenOneMatchesAnInstitutionalName() {
        String payload = payload(80)
                .replace("\"dimensions\":{\"custom_criterion\":80}", "\"dimensions\":{\"test_coverage\":90,\"clarity\":70}")
                .replace("\"justifications\":{\"custom_criterion\":\"Please explain your own reasoning.\"}",
                        "\"justifications\":{\"test_coverage\":\"Covers the edge cases.\",\"clarity\":\"Readable.\"}");
        stored(payload, LlmCorrectionStatus.DONE, 80.0, EVALUATED);

        var response = service.find(ATTEMPT, OWNER, true).orElseThrow();

        assertThat(response.rubricKind()).isEqualTo("MODULAR_CUSTOM");
        assertThat(response.dimensions()).extracting(AiEvaluationResponse.Dimension::key)
                .containsExactly("test_coverage", "clarity");
        assertThat(response.dimensions()).extracting(AiEvaluationResponse.Dimension::score).containsExactly(90, 70);
        assertThat(response.dimensions()).extracting(AiEvaluationResponse.Dimension::justification)
                .containsExactly("Covers the edge cases.", "Readable.");
    }

    @ParameterizedTest
    @ValueSource(strings = {ATTEMPT, COHORT, OWNER})
    void rejectsStoredPayloadsBelongingToAnotherContext(String identity) {
        stored(payload(5).replace(identity, "20000000-0000-4000-8000-000000000099"),
                LlmCorrectionStatus.DONE, 5.0, EVALUATED);
        assertThatThrownBy(() -> service.find(ATTEMPT, OWNER, true)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "{}", "null", "[]"})
    void rejectsMalformedOrIncompleteStoredPayloads(String payload) {
        stored(payload, LlmCorrectionStatus.DONE, 5.0, EVALUATED);
        assertThatThrownBy(() -> service.find(ATTEMPT, OWNER, true)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsMissingPayloadTimestampAndInconsistentScores() {
        stored(null, LlmCorrectionStatus.DONE, 5.0, EVALUATED);
        assertThatThrownBy(() -> service.find(ATTEMPT, OWNER, true)).isInstanceOf(IllegalStateException.class);
        stored(payload(5), LlmCorrectionStatus.DONE, 5.0, null);
        assertThatThrownBy(() -> service.find(ATTEMPT, OWNER, true)).isInstanceOf(IllegalStateException.class);
        stored(payload(5), LlmCorrectionStatus.DONE, 99.0, EVALUATED);
        assertThatThrownBy(() -> service.find(ATTEMPT, OWNER, true)).isInstanceOf(IllegalStateException.class);
        stored(payload(101), LlmCorrectionStatus.DONE, 101.0, EVALUATED);
        assertThatThrownBy(() -> service.find(ATTEMPT, OWNER, true)).isInstanceOf(IllegalStateException.class);
    }

    private void stored(String payload, LlmCorrectionStatus status, Double score, Instant timestamp) {
        when(results.find(ATTEMPT)).thenReturn(Optional.of(LlmCorrectionEntity.builder()
                .status(status).score(score).message(payload).responseDatetime(timestamp).build()));
    }

    static String payload(int score) {
        return """
                {"attempt_id":"%s","course_cohort_id":"%s","learner_id":"%s",
                 "rubric_version_id":"20000000-0000-4000-8000-000000000005","rubric_kind":"MODULAR_CUSTOM",
                 "score":%d,"dimensions":{"custom_criterion":%d},
                 "justifications":{"custom_criterion":"Please explain your own reasoning."},
                 "evaluator":{"provider":"hidden-provider","model":"hidden-model"},
                 "transcript":"hidden conversation","confidence":0.8,"effective_prompt":"hidden",
                 "anchors":"hidden","current_score":99}
                """.formatted(ATTEMPT, COHORT, OWNER, score, score);
    }
}

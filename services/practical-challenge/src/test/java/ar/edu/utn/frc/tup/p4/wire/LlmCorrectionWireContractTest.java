package ar.edu.utn.frc.tup.p4.wire;

import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.CorrectionSummaryResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.services.CorrectionSummaryMapper;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Explicit contract coverage of every changed correction DTO and the new bounded feedback-summary DTO. */
class LlmCorrectionWireContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void fullCorrectionUsesSnakeCaseAndKeepsLlmGradeSeparateFromNullableInternalQualityAndProfile() {
        var response = correction();
        var tree = JSON.readTree(JSON.writeValueAsString(response));
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("correction_id", "challenge_id", "variant_id",
                "attempt_id", "status", "verdict", "quality", "reason", "feedback", "feedback_items", "dimensions",
                "refactoring",
                "profile_version", "rubric", "engine_version", "submitted_sha", "challenge_version_sha", "evaluated_at",
                "grading_feedback");
        assertThat(tree.path("quality").isNull()).isTrue();
        assertThat(tree.path("profile_version").isNull()).isTrue();
        assertThat(tree.path("grading_feedback").path("grade").decimalValue()).isEqualByComparingTo("62.00");
        assertThat(JSON.readValue(JSON.writeValueAsString(response), CorrectionResponse.class)).isEqualTo(response);
    }

    @Test
    void summaryContainsBoundedPublishedGuidanceAndCountsButNoSourceCommentsOrCriterionArrays() {
        var response = CorrectionSummaryMapper.map(correction(), List.of(), false, "en");
        var tree = JSON.readTree(JSON.writeValueAsString(response));
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("attempt_id", "challenge_id", "correction_id", "status",
                "verdict", "reason", "quality", "score_max", "summary_items", "feedback_available", "review_available",
                "submission_available", "evaluated_at", "grading_feedback", "failed_criteria");
        assertThat(tree.path("grading_feedback").propertyNames()).containsExactlyInAnyOrder("feedback_id", "grade", "origin",
                "teacher_modified", "revision", "published_at", "summary", "criterion_count", "comment_count");
        assertThat(tree.path("grading_feedback").path("criterion_count").asInt()).isEqualTo(1);
        assertThat(tree.path("grading_feedback").has("content")).isFalse();
        assertThat(tree.path("grading_feedback").has("comments")).isFalse();
        assertThat(JSON.readValue(JSON.writeValueAsString(response), CorrectionSummaryResponse.class)).isEqualTo(response);
    }

    @Test
    void internalCorrectionKeepsItsExistingFieldsAndDoesNotInventLlmFeedback() {
        var internal = CorrectionResponse.builder().quality(new BigDecimal("90.00")).profileVersion(1)
                .feedback(List.of("Internal observation")).build();
        var response = CorrectionSummaryMapper.map(internal, List.of(), false, "es");
        assertThat(response.quality()).isEqualByComparingTo("90.00");
        assertThat(response.gradingFeedback()).isNull();
        assertThat(internal.getProfileVersion()).isEqualTo(1);
    }

    private static CorrectionResponse correction() {
        var content = new GradingFeedbackResponse.Content("Published guidance", List.of(
                new GradingFeedbackResponse.Criterion("code_quality", "Review the name",
                        "Use clear, descriptive identifiers.")), List.of(), "en");
        var feedback = new GradingFeedbackResponse(UUID.randomUUID(), new BigDecimal("62.00"), "AUTOMATIC", true, 2,
                Instant.parse("2026-10-21T12:00:00Z"), content);
        return CorrectionResponse.builder().attemptId("attempt").challengeId("challenge").correctionId(feedback.feedbackId())
                .status(EngineResultStatus.COMPLETED).profileVersion(null).gradingFeedback(feedback)
                .feedback(List.of(content.summary())).feedbackItems(List.of()).dimensions(List.of())
                .evaluatedAt(feedback.publishedAt()).build();
    }

    @Test
    void feedbackAndKafkaEventsExposeLanguageAndScoringGuidanceInSnakeCase() {
        var content = new GradingFeedbackResponse.Content("Published guidance", List.of(
                new GradingFeedbackResponse.Criterion("code_quality", "Review the name",
                        "Use clear, descriptive identifiers.")), List.of(), "pt");
        var contentTree = JSON.readTree(JSON.writeValueAsString(content));
        assertThat(contentTree.get("language").asText()).isEqualTo("pt");
        assertThat(contentTree.get("criteria").get(0).get("scoring_guidance").asText())
                .isEqualTo("Use clear, descriptive identifiers.");

        var criterion = new ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion(
                "code_quality", "Code quality", new BigDecimal("100"), new BigDecimal("90"),
                "NON_DETERMINISTIC", "Evaluate readability.", "Review the name",
                "Use clear, descriptive identifiers.");
        var payload = new ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload(
                "attempt", new BigDecimal("90.00"), "COMPLETED", UUID.randomUUID(), List.of(criterion),
                true, "course", "cohort", "student", "challenge", "pt");
        var payloadTree = JSON.readTree(JSON.writeValueAsString(payload));
        assertThat(payloadTree.get("feedback_language").asText()).isEqualTo("pt");
        var criterionTree = payloadTree.get("criteria").get(0);
        assertThat(criterionTree.propertyNames()).containsExactlyInAnyOrder(
                "criterion_id", "label", "weight", "score", "source", "description", "feedback", "scoring_guidance");
        assertThat(criterionTree.get("source").asText()).isEqualTo("NON_DETERMINISTIC");
        assertThat(criterionTree.get("description").asText()).isEqualTo("Evaluate readability.");
        assertThat(criterionTree.get("feedback").asText()).isEqualTo("Review the name");
        assertThat(criterionTree.get("scoring_guidance").asText())
                .isEqualTo("Use clear, descriptive identifiers.");
    }

    @Test
    void actualPlanPublicationAndStandaloneEventsCarryMotorCompatibleMixedCriteriaAndOnlyTagV5Language() {
        UUID orgId = UUID.randomUUID();
        var challenge = ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder()
                .id("challenge-1").challengeId("engine-challenge-1").courseId("course-1")
                .courseCohortId("cohort-1").organizationId(orgId).build();
        var attempt = ar.edu.utn.frc.tup.p4.entities.AttemptEntity.builder()
                .id("attempt-1").studentId("student-1").courseCohortId("cohort-1")
                .organizationId(orgId).practicalChallenge(challenge).build();
        attempt.recordFeedbackLanguage("pt");

        // 1) Mixed plan publication through MotorCorrectionPublisher + AttemptEventPayloads (v5 LLM + deterministic)
        var plan = new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan(new BigDecimal("60"), List.of(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Item("short_functions",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("40"), 1, null),
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Item("code_quality",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                        new BigDecimal("60"), 1, null)));
        var rawGrade = new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator().calculate(plan, List.of(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult("short_functions",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("80")),
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult("code_quality",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("90")))).orElseThrow();
        var enrichedItems = List.of(
                rawGrade.items().get(0).withMetadata(
                        "Funciones cortas y simples",
                        "Cada función tiene que ser corta.",
                        "El criterio se cumple parcialmente (80 de 100).",
                        "Cada función o constructor debe mantenerse dentro de los límites configurados."),
                rawGrade.items().get(1).withMetadata(
                        "Code quality",
                        "Assess naming and readability.",
                        "Bom uso de nomes nas classes.",
                        "Use identificadores claros e descritivos em todas as classes."));
        var enrichedGrade = new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade(
                rawGrade.automaticGrade(), rawGrade.suggestedPass(), rawGrade.failedMinimumItemIds(), enrichedItems);

        var publishedGrades = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore.class);
        org.mockito.Mockito.when(publishedGrades.planPinned("attempt-1")).thenReturn(true);
        UUID runId = UUID.randomUUID();
        org.mockito.Mockito.when(publishedGrades.globalPlanRegistered("attempt-1", runId, enrichedGrade.automaticGrade()))
                .thenReturn(true);
        var eventPublisher = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher.class);
        var motorDelivery = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore.class);
        var motorPublisher = new ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher(
                eventPublisher, motorDelivery, publishedGrades);

        motorPublisher.publishPlan("attempt-1", runId, enrichedGrade, false);

        var captor = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload.class);
        org.mockito.Mockito.verify(eventPublisher).publishChallengeCorrected(captor.capture());
        var enrichedPayload = ar.edu.utn.frc.tup.p4.events.kafka.AttemptEventPayloads.corrected(
                captor.getValue(), attempt);
        var wire = JSON.readTree(JSON.writeValueAsString(enrichedPayload));

        assertThat(wire.get("feedback_language").asText()).isEqualTo("pt");
        assertThat(wire.get("criteria")).hasSize(2);
        assertThat(wire.at("/criteria/0/criterion_id").asText()).isEqualTo("short_functions");
        assertThat(wire.at("/criteria/0/source").asText()).isEqualTo("DETERMINISTIC");
        assertThat(wire.at("/criteria/0/label").asText()).isEqualTo("Funciones cortas y simples");
        assertThat(wire.at("/criteria/0/description").asText()).isEqualTo("Cada función tiene que ser corta.");
        assertThat(wire.at("/criteria/0/feedback").asText())
                .isEqualTo("El criterio se cumple parcialmente (80 de 100).");
        assertThat(wire.at("/criteria/0/scoring_guidance").asText())
                .isEqualTo("Cada función o constructor debe mantenerse dentro de los límites configurados.");

        assertThat(wire.at("/criteria/1/criterion_id").asText()).isEqualTo("code_quality");
        assertThat(wire.at("/criteria/1/source").asText()).isEqualTo("NON_DETERMINISTIC");
        assertThat(wire.at("/criteria/1/label").asText()).isEqualTo("Code quality");
        assertThat(wire.at("/criteria/1/description").asText()).isEqualTo("Assess naming and readability.");
        assertThat(wire.at("/criteria/1/feedback").asText()).isEqualTo("Bom uso de nomes nas classes.");
        assertThat(wire.at("/criteria/1/scoring_guidance").asText())
                .isEqualTo("Use identificadores claros e descritivos em todas as classes.");

        // 2) v4 output (no scoring_guidance) never claims feedback_language even when attempt captured "pt"
        var v4Criterion = new ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion(
                "code_quality", "Code quality", new BigDecimal("100"), new BigDecimal("90"),
                "NON_DETERMINISTIC", "Assess naming.", "English v4 feedback.", null);
        var v4Payload = ar.edu.utn.frc.tup.p4.events.kafka.AttemptEventPayloads.corrected(
                new ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload(
                        "attempt-1", new BigDecimal("90.00"), "COMPLETED", runId, List.of(v4Criterion), true),
                attempt);
        var v4Wire = JSON.readTree(JSON.writeValueAsString(v4Payload));
        assertThat(v4Wire.get("feedback_language").isNull()).isTrue();
    }
}

package ar.edu.utn.frc.tup.p4.wire;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.dtos.FailedCriterionResponse;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.services.CorrectionSummaryMapper;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.AttemptSubmissionFilesResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudentFeedbackWireContractTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void newContractsUseSnakeCaseAndOldFeedbackStillDeserializes() throws Exception {
        FeedbackItem item = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public", "fallback")
                .withMessage("feedback.case.failed", "public");
        var json = mapper.readTree(mapper.writeValueAsString(item));
        assertTrue(json.has("message_key"));
        assertTrue(json.has("message_args"));
        assertFalse(json.has("messageKey"));
        assertNull(mapper.readValue("{\"source\":\"CASE\",\"message\":\"legacy\"}", FeedbackItem.class).messageKey());
        var correction = CorrectionResponse.builder().attemptId("attempt").challengeId("challenge")
                .correctionId(UUID.randomUUID()).failedCriteria(List.of(
                        new FailedCriterionResponse("student_tests", new BigDecimal("33.33"), new BigDecimal("50"))))
                .build();
        var summary = mapper.readTree(mapper.writeValueAsString(CorrectionSummaryMapper.map(correction,
                List.of(item), false, "en")));
        for (String key : List.of("attempt_id", "challenge_id", "correction_id", "score_max", "summary_items",
                "feedback_available", "submission_available", "review_available", "evaluated_at")) {
            assertTrue(summary.has(key), key);
        }
        var criterion = summary.get("failed_criteria").get(0);
        assertTrue(criterion.has("criterion_id"));
        assertTrue(criterion.has("score"));
        assertTrue(criterion.has("minimum"));
        assertFalse(criterion.has("criterionId"));
        var metadata = mapper.readTree(mapper.writeValueAsString(new AttemptSubmissionResponse("attempt", "challenge",
                null, null, null, null, false, "challenge")));
        assertTrue(metadata.has("elapsed_to_submission_ms"));
        assertTrue(metadata.has("files_available"));
        var files = mapper.readTree(mapper.writeValueAsString(new AttemptSubmissionFilesResponse("attempt", "sha", List.of())));
        assertTrue(files.has("submitted_sha"));
    }

    @Test
    void codeAndParamsAreOnTheWireOnlyForStageOneKeys() throws Exception {
        FeedbackItem coded = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public", "fallback")
                .withMessage("feedback.case.failed", "public");
        var json = mapper.readTree(mapper.writeValueAsString(coded));
        assertEquals("PRACTICAL_FEEDBACK_CASE_FAILED", json.get("code").asText());
        assertEquals("public", json.get("params").get("caseName").asText());
        var perf = mapper.readTree(mapper.writeValueAsString(FeedbackItem.general(
                ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource.RUNTIME, "PERFORMANCE",
                FeedbackSeverity.WARNING, null, "x").withMessage("feedback.performance", "85.5", "12")));
        assertTrue(perf.get("params").get("score").isNumber());
        assertTrue(perf.get("params").get("averageMs").isNumber());
        var stageTwo = mapper.readTree(mapper.writeValueAsString(coded.withMessage("static.nesting", 3, 3)));
        assertFalse(stageTwo.has("code"));
        assertFalse(stageTwo.has("params"));
        var legacy = mapper.readTree(mapper.writeValueAsString(
                mapper.readValue("{\"source\":\"CASE\",\"message\":\"legacy\"}", FeedbackItem.class)));
        assertFalse(legacy.has("code"));
        assertEquals(coded, mapper.readValue(mapper.writeValueAsString(coded), FeedbackItem.class));
    }

    @Test
    void evaluationResponseExposesCodeAndParamsOfItsFeedbackItems() throws Exception {
        FeedbackItem coded = FeedbackItem.general(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource.CASE,
                "ENVIRONMENT", FeedbackSeverity.ERROR, null, "stored").withMessage("feedback.environment");
        var result = ar.edu.utn.frc.tup.p4.engine.EngineResult.builder()
                .status(ar.edu.utn.frc.tup.p4.engine.EngineResultStatus.ERROR)
                .dimensionResults(List.of()).feedbackItems(List.of(coded)).build();
        var json = mapper.readTree(mapper.writeValueAsString(
                ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse.from(result, "profile")));
        assertEquals("PRACTICAL_FEEDBACK_ENVIRONMENT_ERROR", json.get("feedback_items").get(0).get("code").asText());
        assertTrue(json.get("feedback_items").get(0).get("params").isEmpty());
    }

    @Test
    void gradeRevisionIsOnTheWireOnlyWhenTheReaderIsNotTheStudent() throws Exception {
        var withoutAdjustment = CorrectionResponse.builder().attemptId("attempt").quality(new BigDecimal("90.00"))
                .build();
        var studentJson = mapper.readTree(mapper.writeValueAsString(withoutAdjustment));
        assertFalse(studentJson.has("grade_revision"));
        assertFalse(studentJson.has("final_quality"));

        var adjusted = CorrectionResponse.builder().attemptId("attempt").quality(new BigDecimal("90.00"))
                .gradeRevision(2).finalQuality(new BigDecimal("80.00")).build();
        var professorJson = mapper.readTree(mapper.writeValueAsString(adjusted));
        assertEquals(2, professorJson.get("grade_revision").asInt());
        assertEquals(0, new BigDecimal("80.00").compareTo(professorJson.get("final_quality").decimalValue()));
        assertEquals(0, new BigDecimal("90.00").compareTo(professorJson.get("quality").decimalValue()));

        CorrectionResponse read = mapper.readValue(mapper.writeValueAsString(adjusted), CorrectionResponse.class);
        assertEquals(2, read.getGradeRevision());
        assertEquals(0, new BigDecimal("80.00").compareTo(read.getFinalQuality()));
        assertNull(mapper.readValue(mapper.writeValueAsString(withoutAdjustment), CorrectionResponse.class)
                .getGradeRevision());
    }

    @Test
    void persistedStaticEvidenceRetainsSemanticMessagesAcrossReconstruction() throws Exception {
        var item = FeedbackItem.general(ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource.STATIC,
                "NESTING", FeedbackSeverity.WARNING,
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.COMPLEXITY, "fallback")
                .withMessage("static.nesting", 3, 3);
        var evidence = new ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence(List.of("fallback"), List.of(item),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
        String json = mapper.writeValueAsString(evidence);
        var rows = List.of(ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("COMPLEXITY").state("COMPLETED").subScore(70.0).evidence(json).build(),
                ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity.builder()
                        .dimension("STYLE").state("COMPLETED").subScore(100.0).evidence("{}").build());
        var report = new ar.edu.utn.frc.tup.p4.services.EngineCorrectionMapper().toStaticReport(rows).orElseThrow();
        assertEquals(item, report.getComplexityIssues().get(0));
        assertEquals(List.of("fallback"), report.getComplexityFindings());
    }

    @Test
    void staticMetricsAndTheDimensionExplanationUseSnakeCaseAndKeepAZeroIssueCount() throws Exception {
        var evidence = new ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence(List.of(), List.of(), null, null, null,
                null, null, null, null, null, null, null, 4, 3, 0);
        var dimension = ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse.DimensionResponse.builder()
                .dimension(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.COMPLEXITY)
                .state(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState.NOT_APPLICABLE)
                .weight(BigDecimal.ZERO).evidence(evidence)
                .reason(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason.NO_STATIC_ANALYZER)
                .description("what the dimension measures")
                .build();

        var tree = mapper.readTree(mapper.writeValueAsString(dimension));
        var evidenceTree = tree.get("evidence");

        assertEquals(4, evidenceTree.get("cyclomatic_complexity").asInt());
        assertEquals(3, evidenceTree.get("max_nesting_depth").asInt());
        assertEquals(0, evidenceTree.get("issue_count").asInt());
        assertFalse(evidenceTree.has("cyclomaticComplexity"));
        assertFalse(evidenceTree.has("maxNestingDepth"));
        assertFalse(evidenceTree.has("issueCount"));
        assertEquals("NO_STATIC_ANALYZER", tree.get("reason").asText());
        assertEquals("what the dimension measures", tree.get("description").asText());

        var silent = ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse.DimensionResponse.builder()
                .dimension(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.STYLE)
                .state(ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState.COMPLETED)
                .subScore(BigDecimal.TEN).weight(BigDecimal.TEN).build();
        var silentTree = mapper.readTree(mapper.writeValueAsString(silent));
        assertFalse(silentTree.has("reason"));
        assertFalse(silentTree.has("description"));
    }
}

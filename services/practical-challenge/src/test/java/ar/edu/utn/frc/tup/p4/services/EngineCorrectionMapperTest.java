package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfiles;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.CorrectionSource;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.support.EngineFixtures;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineCorrectionMapperTest {

    private final EngineCorrectionMapper mapper = new EngineCorrectionMapper();

    private final EvaluationProfile profile = EvaluationProfiles.advanced();

    @Test
    void mapsEveryDomainStatusToTheStoredOneAndBack() {
        assertEquals(EngineCorrectionStatus.COMPLETED, mapper.toEntityStatus(EngineResultStatus.COMPLETED));
        assertEquals(EngineCorrectionStatus.NO_COMPILE, mapper.toEntityStatus(EngineResultStatus.NO_COMPILE));
        assertEquals(EngineCorrectionStatus.PARTIAL, mapper.toEntityStatus(EngineResultStatus.PARTIAL_PENDING));
        for (EngineResultStatus status : EngineResultStatus.values()) {
            assertEquals(status, mapper.toDomainStatus(mapper.toEntityStatus(status)));
        }
    }

    @Test
    void mapsTheGivenUpStatusInBothDirections() {
        assertEquals(EngineCorrectionStatus.ERROR, mapper.toEntityStatus(EngineResultStatus.ERROR));
        assertEquals(EngineResultStatus.ERROR, mapper.toDomainStatus(EngineCorrectionStatus.ERROR));
    }

    @Test
    void buildsTheCorrectionOfACompletedEvaluation() {
        EngineResult result = EngineFixtures.completed(profile);
        Instant now = Instant.now();

        EngineCorrectionEntity correction = mapper.toCorrection(null, profileEntity(), null, result, now);

        assertEquals(EngineCorrectionStatus.COMPLETED, correction.getStatus());
        assertEquals(0, result.getQuality().compareTo(correction.getQuality()));
        assertEquals("PASSED", correction.getSuggestedVerdict());
        assertEquals(3, correction.getProfileVersion());
        assertEquals(60.0, correction.getApprovalThreshold());
        assertEquals(EngineCorrectionMapper.ENGINE_VERSION, correction.getEngineVersion());
        assertEquals(now, correction.getCreationDatetime());
    }

    @Test
    void aPendingEvaluationHasNoQualityNorVerdict() {
        EngineCorrectionEntity correction = mapper.toCorrection(null, profileEntity(), null,
                EngineFixtures.pending(profile), Instant.now());

        assertEquals(EngineCorrectionStatus.PARTIAL, correction.getStatus());
        assertNull(correction.getQuality());
        assertNull(correction.getSuggestedVerdict());
    }

    @Test
    void mapsEveryScoredDimensionWithItsSourceAndState() {
        EngineResult result = EngineFixtures.completed(profile);

        List<CorrectionDimensionEntity> rows = mapper.toDimensions(null, result);

        assertEquals(4, rows.size());
        CorrectionDimensionEntity correctness = row(rows, "CORRECTNESS");
        assertEquals(CorrectionSource.SANDBOX, correctness.getSource());
        assertEquals("COMPLETED", correctness.getState());
        assertEquals(100.0, correctness.getSubScore());
        assertEquals(CorrectionSource.STATIC, row(rows, "STYLE").getSource());
    }

    @Test
    void keepsTheStaticFindingsInTheEvidenceOfTheStaticDimensions() {
        List<CorrectionDimensionEntity> rows = mapper.toDimensions(null, EngineFixtures.completed(profile));

        assertTrue(row(rows, "COMPLEXITY").getEvidence().contains(EngineFixtures.COMPLEXITY_FINDING));
        assertTrue(row(rows, "STYLE").getEvidence().contains(EngineFixtures.STYLE_FINDING));
    }

    @Test
    void keepsTheRunMetricsInTheEvidenceOfTheSandboxDimensions() {
        List<CorrectionDimensionEntity> rows = mapper.toDimensions(null, EngineFixtures.completed(profile));

        assertTrue(row(rows, "CORRECTNESS").getEvidence().contains("\"tests_passed\":2"));
        assertTrue(row(rows, "PERFORMANCE").getEvidence().contains("\"avg_execution_time_ms\":50"));
    }

    @Test
    void aPendingDimensionHasNoScoreNorEvidence() {
        List<CorrectionDimensionEntity> rows = mapper.toDimensions(null, EngineFixtures.pending(profile));

        CorrectionDimensionEntity correctness = row(rows, "CORRECTNESS");
        assertEquals("PENDING_SANDBOX", correctness.getState());
        assertNull(correctness.getSubScore());
        assertNull(correctness.getContribution());
        assertNull(correctness.getEvidence());
        assertEquals("COMPLETED", row(rows, "COMPLEXITY").getState());
    }

    @Test
    void aNoCompileEvaluationKeepsOnlyTheStaticDimensions() {
        List<CorrectionDimensionEntity> rows = mapper.toDimensions(null, EngineFixtures.noCompile(profile));

        assertEquals(2, rows.size());
        assertTrue(rows.stream().allMatch(row -> row.getSource() == CorrectionSource.STATIC));
    }

    @Test
    void rebuildsTheStaticReportFromTheStoredDimensions() {
        List<CorrectionDimensionEntity> rows = mapper.toDimensions(null, EngineFixtures.pending(profile));

        StaticAnalysisReport report = mapper.toStaticReport(rows).orElseThrow();

        StaticAnalysisReport original = EngineFixtures.staticReport();
        assertEquals(0, original.getComplexityScore().compareTo(report.getComplexityScore()));
        assertEquals(0, original.getStyleScore().compareTo(report.getStyleScore()));
        assertEquals(original.getComplexityFindings(), report.getComplexityFindings());
        assertEquals(original.getStyleFindings(), report.getStyleFindings());
    }

    @Test
    void thereIsNoStaticReportWhenNoStaticDimensionWasScored() {
        List<CorrectionDimensionEntity> notScored = List.of(
                dimension("COMPLEXITY", "NOT_APPLICABLE", null), dimension("STYLE", "NOT_APPLICABLE", null));

        assertTrue(mapper.toStaticReport(notScored).isEmpty());
        assertTrue(mapper.toStaticReport(List.of()).isEmpty());
    }

    @Test
    void keepsTheStructuralMetricsWhenItRebuildsTheStaticReport() {
        EngineResult result = EngineFixtures.completed(profile).toBuilder()
                .staticReport(StaticAnalysisReport.builder()
                        .complexityScore(BigDecimal.valueOf(80)).styleScore(BigDecimal.valueOf(90))
                        .complexityFindings(List.of()).styleFindings(List.of())
                        .cyclomaticComplexity(12).maxNestingDepth(3).build())
                .build();

        StaticAnalysisReport report = mapper.toStaticReport(mapper.toDimensions(null, result)).orElseThrow();

        assertEquals(12, report.getCyclomaticComplexity());
        assertEquals(3, report.getMaxNestingDepth());
    }

    @Test
    void keepsTheParseFailureFlagWhenItRebuildsTheStaticReport() {
        EngineResult result = EngineFixtures.completed(profile).toBuilder()
                .staticReport(StaticAnalysisReport.builder()
                        .complexityScore(BigDecimal.valueOf(80)).styleScore(BigDecimal.valueOf(90))
                        .complexityFindings(List.of()).styleFindings(List.of())
                        .parseFailure(true).build())
                .build();

        StaticAnalysisReport report = mapper.toStaticReport(mapper.toDimensions(null, result)).orElseThrow();

        assertTrue(report.isParseFailure());
    }

    @Test
    void aStaticDimensionWithoutEvidenceRebuildsWithNoFindings() {
        List<CorrectionDimensionEntity> rows = List.of(
                dimension("COMPLEXITY", "COMPLETED", 90.0), dimension("STYLE", "COMPLETED", 95.0));

        StaticAnalysisReport report = mapper.toStaticReport(rows).orElseThrow();

        assertNotNull(report.getComplexityScore());
        assertTrue(report.getComplexityFindings().isEmpty());
        assertEquals(0, BigDecimal.valueOf(95).compareTo(report.getStyleScore()));
    }

    private CorrectionDimensionEntity row(List<CorrectionDimensionEntity> rows, String dimension) {
        return rows.stream().filter(row -> dimension.equals(row.getDimension())).findFirst().orElseThrow();
    }

    private CorrectionDimensionEntity dimension(String name, String state, Double subScore) {
        return CorrectionDimensionEntity.builder().dimension(name).state(state).subScore(subScore).build();
    }

    @Test
    void joinsTheFeedbackLinesAndLeavesNullWhenThereIsNone() {
        assertEquals("first\nsecond", mapper.feedbackText(List.of("first", "second")));
        assertNull(mapper.feedbackText(List.of()));
        assertNull(mapper.feedbackText(null));
    }

    @Test
    void aHugeFeedbackIsCutAndMarked() {
        String text = mapper.feedbackText(List.of("x".repeat(EngineCorrectionMapper.MAX_FEEDBACK_LENGTH * 2)));

        assertEquals(EngineCorrectionMapper.MAX_FEEDBACK_LENGTH, text.length());
        assertTrue(text.endsWith(EngineCorrectionMapper.TRUNCATION_MARK));
    }

    @Test
    void readEvidenceOfUnreadableJsonIsEmpty() {
        assertTrue(mapper.readEvidence("{ not-json").isEmpty());
    }

    @Test
    void serializesTheFeedbackItemsOnlyWhenThereAreSome() {
        assertNull(mapper.feedbackItemsJson(null));
        assertNull(mapper.feedbackItemsJson(List.of()));

        String json = mapper.feedbackItemsJson(List.of(EngineFixtures.STYLE_ISSUE));

        assertNotNull(json);
        assertTrue(json.contains("NAMING"));
    }

    @Test
    void readsBackTheStoredFeedbackItemsAndToleratesGarbage() {
        assertTrue(mapper.readFeedbackItems(null).isEmpty());
        assertTrue(mapper.readFeedbackItems("   ").isEmpty());
        assertTrue(mapper.readFeedbackItems("{ not-json").isEmpty());

        String json = mapper.feedbackItemsJson(List.of(EngineFixtures.STYLE_ISSUE));

        assertEquals(List.of(EngineFixtures.STYLE_ISSUE), mapper.readFeedbackItems(json).orElseThrow());
    }

    @Test
    void storedFeedbackNeverPersistsTheDerivedCodeAndStillExposesItOnRead() {
        var coded = EngineFixtures.STYLE_ISSUE.withMessage("feedback.case.failed", "public");

        String json = mapper.feedbackItemsJson(List.of(coded));

        assertTrue(json.contains("message_key"));
        assertFalse(json.contains("\"code\""));
        assertFalse(json.contains("\"params\""));
        var read = mapper.readFeedbackItems(json).orElseThrow().get(0);
        assertEquals("PRACTICAL_FEEDBACK_CASE_FAILED", read.code());
        assertEquals("public", read.params().get("caseName"));
    }

    @Test
    void oldStoredRowsWithoutMessageKeyHaveNoCode() {
        String legacy = "[{\"source\":\"CASE\",\"message\":\"legacy\"}]";

        var read = mapper.readFeedbackItems(legacy).orElseThrow().get(0);

        assertNull(read.code());
        assertNull(read.params());
    }

    private EvaluationProfileEntity profileEntity() {
        return EvaluationProfileEntity.builder()
                .name("advanced")
                .version(3)
                .correctnessThreshold(60.0)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21-sandbox")
                .active(true)
                .build();
    }

    @Test
    void completingTheSandboxKeepsTheStoredEvidenceOfTheCriteriaBlock() {
        CorrectionDimensionEntity stored = dimension("CUSTOM_CRITERIA", "COMPLETED", 80.0);
        stored.applyScore(80.0, 40.0, 32.0, "COMPLETED", "{\"findings\":[\"Rule [rule]: score 80\"]}");
        var rebuilt = mapper.toCriteriaReport(List.of(stored)).orElseThrow();
        EngineResult result = EngineResult.builder().criteriaReport(rebuilt).build();
        DimensionResult scored = DimensionResult.builder().dimensionType(DimensionType.CUSTOM_CRITERIA)
                .source(EvaluationSource.STATIC).state(DimensionState.COMPLETED)
                .subScore(BigDecimal.valueOf(80)).weight(BigDecimal.valueOf(40))
                .contribution(BigDecimal.valueOf(32)).build();

        mapper.updateDimension(stored, scored, result);

        assertEquals("{\"findings\":[\"Rule [rule]: score 80\"]}", stored.getEvidence());
    }
}

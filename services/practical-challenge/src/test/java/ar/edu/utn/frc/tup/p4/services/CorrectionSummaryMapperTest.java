package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionResponse;
import ar.edu.utn.frc.tup.p4.dtos.FailedCriterionResponse;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorrectionSummaryMapperTest {
    @Test
    void keepsStaticEvidenceAlongsideTestErrorsAndDeduplicatesBeforeTranslation() {
        FeedbackItem failure = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public-case", "fallback")
                .withMessage("feedback.case.failed", "public-case");
        FeedbackItem observation = FeedbackItem.general(FeedbackSource.STATIC, "NESTING", FeedbackSeverity.WARNING,
                DimensionType.COMPLEXITY, "static").withMessage("static.nesting", 3, 3);
        var summary = CorrectionSummaryMapper.map(CorrectionResponse.builder().quality(BigDecimal.valueOf(99))
                .correctionId(UUID.randomUUID()).build(), List.of(failure, failure,
                        FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "second", "second"),
                        FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "third", "third"), observation),
                false, "en");
        assertEquals(3, summary.summaryItems().size());
        assertTrue(summary.summaryItems().stream().anyMatch(item -> item.source() == FeedbackSource.STATIC));
        assertEquals("Case «public-case» did not pass.", summary.summaryItems().get(0).message());
        assertEquals(BigDecimal.valueOf(99), summary.quality());
    }

    @Test
    void theStyleDeductionNoteReachesTheSummaryEvenWhenSevenStyleFindingsOutrankIt() {
        List<FeedbackItem> evidence = new java.util.ArrayList<>();
        for (int line = 1; line <= 7; line++) {
            evidence.add(FeedbackItem.at(FeedbackSource.STATIC, "DUPLICATE_LITERAL", FeedbackSeverity.WARNING,
                    DimensionType.STYLE, new FeedbackItem.CodeLocation("Main.java", "run", line, null), "literal"));
        }
        evidence.add(FeedbackItem.general(FeedbackSource.CASE, "ALL_CASES_PASSED", FeedbackSeverity.INFO,
                DimensionType.CORRECTNESS, "all passed"));
        evidence.add(FeedbackItem.general(FeedbackSource.CASE, "STYLE_DEDUCTION", FeedbackSeverity.INFO,
                DimensionType.STYLE, "style took points"));

        List<FeedbackItem> selected = CorrectionSummaryMapper.select(evidence);

        assertEquals(3, selected.size());
        assertEquals(List.of("DUPLICATE_LITERAL", "STYLE_DEDUCTION", "ALL_CASES_PASSED"),
                selected.stream().map(FeedbackItem::category).toList());
    }

    @Test
    void theCorrectnessGateNoteReplacesTheLastItemAndKeepsAStaticFinding() {
        List<FeedbackItem> evidence = List.of(
                FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "a", "a"),
                FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "b", "b"),
                FeedbackItem.at(FeedbackSource.STATIC, "NESTING", FeedbackSeverity.WARNING, DimensionType.STYLE,
                        new FeedbackItem.CodeLocation("Main.java", "run", 3, null), "nesting"),
                FeedbackItem.general(FeedbackSource.CASE, "CORRECTNESS_GATE", FeedbackSeverity.INFO,
                        DimensionType.CORRECTNESS, "gate"));

        List<FeedbackItem> selected = CorrectionSummaryMapper.select(evidence);

        assertEquals(3, selected.size());
        assertTrue(selected.stream().anyMatch(item -> "CORRECTNESS_GATE".equals(item.category())));
        assertTrue(selected.stream().anyMatch(item -> item.source() == FeedbackSource.STATIC));
    }

    @Test
    void anExplanationNoteIsNotDuplicatedWhenItAlreadyMadeTheSelection() {
        List<FeedbackItem> evidence = List.of(
                FeedbackItem.general(FeedbackSource.CASE, "STYLE_DEDUCTION", FeedbackSeverity.INFO,
                        DimensionType.STYLE, "style took points"));

        assertEquals(1, CorrectionSummaryMapper.select(evidence).size());
    }

    @Test
    void legacyTextIsAvailableWithoutInventedFindingsAndZeroRemainsZero() {
        var result = CorrectionSummaryMapper.map(CorrectionResponse.builder().feedback(List.of("legacy"))
                .quality(BigDecimal.ZERO).build(), List.of(), false, "en");
        assertTrue(result.feedbackAvailable());
        assertEquals(BigDecimal.ZERO, result.quality());
        assertTrue(result.summaryItems().isEmpty());
    }

    @Test
    void summaryCarriesFailedGradingCriteriaForStudents() {
        var criterion = new FailedCriterionResponse("student_tests", new BigDecimal("33.33"), new BigDecimal("50"));
        var correction = CorrectionResponse.builder().failedCriteria(List.of(criterion)).build();

        var result = CorrectionSummaryMapper.map(correction, List.of(), false, "en");

        assertEquals(List.of(criterion), result.failedCriteria());
    }
}

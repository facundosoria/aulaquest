package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriterionResult;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Builds the evidence of the criteria dimension out of the fields the evidence already has, so the
 * correction contract only grows by data and no existing client breaks: one summary line per criterion in
 * {@code findings} (state, score, weight, exact tool and version, or the reason it is pending) and one
 * located item per finding in {@code issues}, whose {@code category} is the id of the criterion.
 */
@SuppressWarnings("PMD.CommentSize")
final class CriteriaEvidence {

    /** Most located items kept in the whole dimension. */
    private static final int MAX_ISSUES = 200;

    private CriteriaEvidence() {
    }

    /**
     * Evidence of the block.
     * @param report the result of the block, or null
     * @return the evidence, or null when there is nothing to show
     */
    static DimensionEvidence of(CriteriaReport report) {
        if (report == null) {
            return null;
        }
        List<String> findings = new ArrayList<>();
        List<FeedbackItem> issues = new ArrayList<>();
        for (CriterionResult result : report.results()) {
            findings.add(summary(result));
            for (Evidence evidence : result.evidence()) {
                if (issues.size() < MAX_ISSUES) {
                    // The key identifies the rule: the why-it-matters and how-to-improve texts live in the properties.
                    issues.add(FeedbackItem.at(FeedbackSource.STATIC, result.criterionId(), severity(result),
                            DimensionType.CUSTOM_CRITERIA, new FeedbackItem.CodeLocation(evidence.file(), null,
                                    evidence.line(), null), evidence.message()).withMessage("criteria."
                            + StudentCriteriaFeedback.baseId(result.criterionId()) + "." + evidence.rule()));
                }
            }
        }
        return new DimensionEvidence(findings, issues, null, null, null, null, null, null, null, null, null, null,
                null, null, null);
    }

    private static FeedbackSeverity severity(CriterionResult result) {
        return result.status() == CriterionStatus.COMPLETED ? FeedbackSeverity.WARNING : FeedbackSeverity.INFO;
    }

    private static String summary(CriterionResult result) {
        String tool = result.tool() == null ? "" : " | " + result.tool() + " " + result.toolVersion();
        String coverage = result.coverage() == null ? "" : " | cobertura " + result.coverage();
        String detail = result.status() == CriterionStatus.COMPLETED
                ? "puntaje " + result.score().toPlainString() + " (peso " + result.weightInBlock().toPlainString()
                + "% del bloque, " + result.totalFindings() + " hallazgos)"
                : result.status() + (result.reason() == null ? "" : ": " + result.reason());
        String how = result.interpretation().isEmpty() ? ""
                : " | " + result.interpretation().stream().collect(Collectors.joining(" / "));
        return result.name() + " [" + result.criterionId() + "]: " + detail + tool + coverage + how;
    }
}

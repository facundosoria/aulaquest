package ar.edu.utn.frc.tup.p4.engine.dimension;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalysisReport;

import java.math.BigDecimal;

/**
 * Closed catalog of the reasons why a dimension carries no score the reader can use. It is a wire code:
 * the student reads it next to the dimension and the description explains it in their language. A
 * dimension whose state and score already say everything (COMPLETED with weight, or a dimension still
 * being graded) carries no reason.
 */
@SuppressWarnings("PMD.CommentSize")
public enum DimensionReason {

    /**
     * The rubric weighs the dimension zero, so its score neither adds nor subtracts.
     */
    WEIGHT_ZERO,

    /**
     * The static analyzer could not parse all of the source. The dimension may have no score at all, or
     * a score computed from the files that were read; either way it does not describe the whole source.
     */
    PARSE_FAILURE,

    /**
     * The language has a static analyzer, but it could not produce a trustworthy report this time.
     */
    STATIC_ANALYSIS_UNAVAILABLE,

    /**
     * The language has no static analyzer at all, so the static dimensions do not apply to it.
     */
    NO_STATIC_ANALYZER;

    /**
     * Why a dimension of a live evaluation carries no usable score. A static dimension is
     * {@code NOT_APPLICABLE} only when there is no report (the language has no analyzer) or the analyzer
     * declared itself unavailable, so the unavailable reason is read before the parse failure flag: an
     * analyzer that could not run sets both. A source that could not be parsed leaves the dimension
     * {@code COMPLETED}, with or without a score, and says {@link #PARSE_FAILURE} in both cases.
     * @param state the state of the dimension
     * @param type the dimension
     * @param weight the weight applied to the dimension, may be null
     * @param report the static report of the evaluation, may be null
     * @return the reason, or null when the dimension needs none
     */
    public static DimensionReason forEvaluation(DimensionState state, DimensionType type, BigDecimal weight,
            StaticAnalysisReport report) {
        if (!isStaticAnalysis(type)) {
            return state == DimensionState.COMPLETED && isZero(weight) ? WEIGHT_ZERO : null;
        }
        if (state == DimensionState.NOT_APPLICABLE) {
            return notApplicableStatic(report);
        }
        if (state != DimensionState.COMPLETED) {
            return null;
        }
        if (report != null && report.isParseFailure()) {
            return PARSE_FAILURE;
        }
        return isZero(weight) ? WEIGHT_ZERO : null;
    }

    private static DimensionReason notApplicableStatic(StaticAnalysisReport report) {
        if (report == null) {
            return NO_STATIC_ANALYZER;
        }
        if (report.getUnavailableReason() != null) {
            return STATIC_ANALYSIS_UNAVAILABLE;
        }
        return report.isParseFailure() ? PARSE_FAILURE : null;
    }

    /**
     * Why a stored dimension carries no usable score. A stored row keeps the state, the weight, the score
     * and the parse-failure flag of the analysis, which is kept on the complexity row only, so the caller
     * passes the flag of the correction and not the one of the row. Whether the language has an analyzer is
     * a fact of the language. A static dimension is {@code NOT_APPLICABLE} only for a language without
     * analyzer or an analyzer that was unavailable, whatever the parse flag says.
     * @param state the stored state
     * @param type the dimension
     * @param weight the stored weight, may be null
     * @param parseFailure whether the stored analysis of the correction could not parse the source
     * @param analyzerAvailable whether the language has a static analyzer
     * @return the reason, or null when the dimension needs none
     */
    public static DimensionReason forStored(DimensionState state, DimensionType type, Double weight,
            boolean parseFailure, boolean analyzerAvailable) {
        if (!isStaticAnalysis(type)) {
            return state == DimensionState.COMPLETED && isZero(weight) ? WEIGHT_ZERO : null;
        }
        if (state == DimensionState.NOT_APPLICABLE) {
            return analyzerAvailable ? STATIC_ANALYSIS_UNAVAILABLE : NO_STATIC_ANALYZER;
        }
        if (state != DimensionState.COMPLETED) {
            return null;
        }
        if (parseFailure) {
            return PARSE_FAILURE;
        }
        return isZero(weight) ? WEIGHT_ZERO : null;
    }

    private static boolean isStaticAnalysis(DimensionType type) {
        return type == DimensionType.COMPLEXITY || type == DimensionType.STYLE;
    }

    private static boolean isZero(BigDecimal weight) {
        return weight != null && weight.signum() == 0;
    }

    private static boolean isZero(Double weight) {
        return weight != null && weight == 0.0;
    }
}

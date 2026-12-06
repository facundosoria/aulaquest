package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.EngineResult;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.engine.Verdict;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionReason;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionResult;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.dimension.EvaluationSource;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringEvidenceProjection;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of evaluating one solution. It never carries the tests or their
 * expected output.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class EvaluationResponse {

    /**
     * Overall outcome of the evaluation.
     */
    private EngineResultStatus status;

    /**
     * Suggested pass/fail reading; null unless the status is COMPLETED
     * or NO_COMPILE.
     */
    private Verdict verdict;

    /**
     * Overall quality, 0-100; null unless the status is COMPLETED.
     */
    private BigDecimal quality;

    /**
     * Id of the profile the solution was scored against.
     */
    @JsonProperty("profile_id")
    private String profileId;

    /**
     * How many test cases were requested.
     */
    @JsonProperty("tests_total")
    private int testsTotal;

    /**
     * How many test cases passed; null while unknown.
     */
    @JsonProperty("tests_passed")
    private Integer testsPassed;

    /**
     * Student-facing feedback, most impactful first.
     */
    private List<String> feedback;

    /**
     * Compiler output; null unless the status is NO_COMPILE.
     */
    @JsonProperty("compilation_error")
    private String compilationError;

    /**
     * Weighted result of every dimension.
     */
    private List<DimensionResponse> dimensions;

    /**
     * The feedback with its structure: where each item comes from, its
     * severity and, when it can, the file, method and line it points at.
     * Same order as {@link #feedback}. Never carries an expected value.
     */
    @JsonProperty("feedback_items")
    private List<FeedbackItem> feedbackItems;

    /**
     * Deterministic refactoring evidence, absent for other modalities.
     */
    private Object refactoring;

    /**
     * Builds the response from the engine's domain result.
     * @param result the domain evaluation
     * @param profileId id of the profile it was scored against
     * @return the response to send
     */
    public static EvaluationResponse from(EngineResult result, String profileId) {
        return EvaluationResponse.builder()
                .status(result.getStatus())
                .verdict(result.getVerdict())
                .quality(result.getQuality())
                .profileId(profileId)
                .testsTotal(result.getTestsTotal())
                .testsPassed(result.getTestsPassed())
                .feedback(result.getFeedback())
                .compilationError(result.getCompilationError())
                .dimensions(result.getDimensionResults().stream()
                        .map(dimension -> DimensionResponse.from(dimension, result))
                        .toList())
                .feedbackItems(result.getFeedbackItems())
                .refactoring(RefactoringEvidenceProjection.parse(result.getRefactoringEvidence()))
                .build();
    }

    /**
     * Weighted result of one dimension.
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class DimensionResponse {

        /**
         * The dimension this result is for.
         */
        private DimensionType dimension;

        /**
         * Where the score comes from.
         */
        private EvaluationSource source;

        /**
         * Lifecycle state of the dimension.
         */
        private DimensionState state;

        /**
         * Score of the dimension on its own, 0-100; null unless COMPLETED.
         */
        @JsonProperty("sub_score")
        private BigDecimal subScore;

        /**
         * Weight of the dimension after renormalizing, 0-100.
         */
        private BigDecimal weight;

        /**
         * Amount the dimension added to the quality; null while unknown.
         */
        private BigDecimal contribution;

        /**
         * What backs the score, restricted to what the student may see;
         * null while the dimension is not COMPLETED or has nothing to show.
         */
        private DimensionEvidence evidence;

        /**
         * Closed code that explains why the dimension has no usable score: weight zero, a
         * parse failure, an unavailable static analysis or a language without an analyzer.
         * Null when the dimension needs no explanation.
         */
        @JsonProperty("reason")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private DimensionReason reason;

        /**
         * Localized sentence that tells the student what the dimension measures and how it
         * counts. It is filled on read, where the language and the rubric are known; null elsewhere.
         */
        @JsonProperty("description")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        private String description;

        /**
         * Builds the response of one dimension from its domain result.
         * @param result the domain result of the dimension
         * @param evaluation the evaluation it belongs to, for its evidence and its static
         *        report
         * @return the response to send
         */
        static DimensionResponse from(DimensionResult result, EngineResult evaluation) {
            DimensionEvidence evidence = DimensionEvidence.of(result, evaluation);
            return DimensionResponse.builder()
                    .dimension(result.getDimensionType())
                    .source(result.getSource())
                    .state(result.getState())
                    .subScore(result.getSubScore())
                    .weight(result.getWeight())
                    .contribution(result.getContribution())
                    .evidence(evidence == null ? null : evidence.forStudent(result.getDimensionType()))
                    .reason(DimensionReason.forEvaluation(result.getState(), result.getDimensionType(),
                            result.getWeight(), evaluation.getStaticReport()))
                    .build();
        }
    }
}

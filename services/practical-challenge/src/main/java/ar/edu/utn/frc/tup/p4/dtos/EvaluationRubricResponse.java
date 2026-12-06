package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Complete server-owned rubric identity and authoring projection.
 * @param mode preset or custom
 * @param evaluationProfileId exact stored reference
 * @param profileName stored profile name
 * @param profileVersion immutable profile version
 * @param presetName published preset or custom base name
 * @param presetVersion exact preset or base version
 * @param language supported language
 * @param correctnessThreshold read-only minimum correctness; {@code correctness_minimum} repeats it with a name
 *        that is not confused with the pass mark of the Motor
 * @param weights raw dimension percentages
 * @param styleChecks style criteria the rubric evaluates, in catalog order
 * @param applicableDimensions weight keys the language of the rubric can produce
 * @param availableStyleChecks style criteria the language offers, in catalog order
 * @param criteria configurable criteria block, absent for a rubric without one
 * @param effectiveWeights share of the final grade each dimension really takes, absent without criteria
 * @param libraryName display name of a professor library profile, absent for any other profile
 */
@SuppressWarnings("PMD.CommentSize")
public record EvaluationRubricResponse(
        @JsonProperty("mode") String mode,
        @JsonProperty("evaluation_profile_id") UUID evaluationProfileId,
        @JsonProperty("profile_name") String profileName,
        @JsonProperty("profile_version") int profileVersion,
        @JsonProperty("preset_name") String presetName,
        @JsonProperty("preset_version") int presetVersion,
        @JsonProperty("language") ProgrammingLanguage language,
        @JsonProperty("correctness_threshold") Double correctnessThreshold,
        @JsonProperty("weights") Weights weights,
        @JsonProperty("style_checks") List<String> styleChecks,
        @JsonProperty("applicable_dimensions") List<String> applicableDimensions,
        @JsonProperty("available_style_checks") List<String> availableStyleChecks,
        @JsonProperty("criteria") @JsonInclude(JsonInclude.Include.NON_NULL) CriteriaView criteria,
        @JsonProperty("effective_weights") @JsonInclude(JsonInclude.Include.NON_NULL)
        Map<String, BigDecimal> effectiveWeights,
        @JsonProperty("library_name") @JsonInclude(JsonInclude.Include.NON_NULL) String libraryName) {

    /**
     * The minimum correctness of the rubric, under the name that says what it is: the percentage of correctness
     * below which the other dimensions do not count. It is the same value as {@code correctness_threshold}, which
     * stays for compatibility. It is not the grade the Motor needs to pass the exercise.
     * @return the minimum correctness, 0 to 100
     */
    @JsonProperty(value = "correctness_minimum", access = JsonProperty.Access.READ_ONLY)
    public Double correctnessMinimum() {
        return correctnessThreshold;
    }

    /**
     * Raw percentages, before applicability reweighting and correctness cap.
     * @param correctness correctness percentage
     * @param performance performance percentage
     * @param complexity complexity percentage
     * @param style style percentage
     * @param customCriteria percentage of the criteria block, absent for a rubric without one
     */
    public record Weights(
            @JsonProperty("correctness") int correctness,
            @JsonProperty("performance") int performance,
            @JsonProperty("complexity") int complexity,
            @JsonProperty("style") int style,
            @JsonProperty("custom_criteria") @JsonInclude(JsonInclude.Include.NON_NULL) Integer customCriteria) {

        /**
         * Four base percentages and no criteria block.
         * @param base1 correctness percentage
         * @param base2 performance percentage
         * @param base3 complexity percentage
         * @param base4 style percentage
         */
        public Weights(int base1, int base2, int base3, int base4) {
            this(base1, base2, base3, base4, null);
        }

        /**
         * Same text as before the criteria block existed when the rubric has none.
         * @return the readable form
         */
        @Override
        public String toString() {
            String text = "Weights[correctness=" + correctness + ", performance=" + performance
                    + ", complexity=" + complexity + ", style=" + style;
            return customCriteria == null ? text + "]" : text + ", customCriteria=" + customCriteria + "]";
        }
    }
}

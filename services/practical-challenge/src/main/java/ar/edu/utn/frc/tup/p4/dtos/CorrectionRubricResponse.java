package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The rubric a correction was scored with, read from the immutable profile
 * linked to that correction and never from the challenge's current rubric.
 * A member that cannot be rebuilt with certainty is null.
 * @param mode preset or custom
 * @param presetName published preset, or the base of a custom rubric
 * @param presetVersion exact version of that preset
 * @param profileName stored name of the rubric profile
 * @param profileVersion immutable version of the rubric profile
 * @param correctnessThreshold minimum correctness of the rubric, a percentage that says nothing about the tests;
 *        {@code correctness_minimum} repeats it with a name that is not confused with the pass mark of the Motor
 * @param weights raw dimension percentages, before applicability reweighting
 * @param styleChecks ids of the style criteria that were evaluated, in catalog order
 */
@SuppressWarnings("PMD.CommentSize")
public record CorrectionRubricResponse(
        @JsonProperty("mode") String mode,
        @JsonProperty("preset_name") String presetName,
        @JsonProperty("preset_version") Integer presetVersion,
        @JsonProperty("profile_name") String profileName,
        @JsonProperty("profile_version") Integer profileVersion,
        @JsonProperty("correctness_threshold") Double correctnessThreshold,
        @JsonProperty("weights") EvaluationRubricResponse.Weights weights,
        @JsonProperty("style_checks") List<String> styleChecks) {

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
}

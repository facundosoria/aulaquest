package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Rubric metadata a refactoring challenge of an available language can produce.
 * @param applicableDimensions rubric weight keys the refactoring analyzer can produce
 * @param availableStyleChecks refactoring style criteria the language offers, in catalog order
 * @param defaultStyleChecks refactoring style criteria evaluated when the rubric does not choose
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalRefactoringEvaluationResponse(
        @JsonProperty("applicable_dimensions") List<String> applicableDimensions,
        @JsonProperty("available_style_checks") List<String> availableStyleChecks,
        @JsonProperty("default_style_checks") List<String> defaultStyleChecks) {
}

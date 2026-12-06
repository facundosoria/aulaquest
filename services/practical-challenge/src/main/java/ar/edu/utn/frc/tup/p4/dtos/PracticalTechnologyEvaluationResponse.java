package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Rubric metadata of an available language: what a rubric of that language can weigh and check.
 * @param applicableDimensions rubric weight keys the language can produce
 * @param availableStyleChecks style criteria the language offers, in catalog order
 * @param defaultStyleChecks style criteria a rubric evaluates when it does not choose
 * @param refactoring refactoring-specific metadata, null when the language has no refactoring analyzer
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalTechnologyEvaluationResponse(
        @JsonProperty("applicable_dimensions") List<String> applicableDimensions,
        @JsonProperty("available_style_checks") List<String> availableStyleChecks,
        @JsonProperty("default_style_checks") List<String> defaultStyleChecks,
        @JsonProperty("refactoring") PracticalRefactoringEvaluationResponse refactoring) {
}

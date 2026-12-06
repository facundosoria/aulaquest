package ar.edu.utn.frc.tup.p4.composition.web;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The two draft files exactly as the editor holds them. They travel as text so the server reads the same
 * bytes it would store; nothing is saved by validating.
 * @param compositionJson content of the public topology file
 * @param evaluationJson content of the private evaluation file, absent when the draft has none
 * @param gradingYaml content of {@code tests/grading.yml}, absent when the editor does not send it: the verdict
 *        then warns from the declared hidden tests, because it cannot know which suites score each component
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionValidationRequest(
        @JsonProperty("composition_json") String compositionJson,
        @JsonProperty("evaluation_json") String evaluationJson,
        @JsonProperty("grading_yaml") String gradingYaml) {
}

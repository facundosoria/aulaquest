package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse.V1ProjectionView;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Composition of a challenge as the canonical refs hold it. Hidden tests are only counted: their ids and paths
 * never leave the server.
 * @param challengeId the challenge
 * @param baseline the refs the answer was read at, null when there is no saved revision to compare against
 * @param status {@code ABSENT}, {@code PRESENT} or {@code INVALID}
 * @param compositionSha256 raw hash of the stored public file
 * @param compositionCanonicalSha256 canonical hash of the stored public file
 * @param evaluationSha256 raw hash of the private file
 * @param publishable whether the composition could be published (publication itself is disabled)
 * @param v1Projection what version 1 would make of it
 * @param selectedComponents ids the professor chose to evaluate
 * @param components the components
 * @param diagnostics what is wrong; never repeats file content
 * @param warnings what the professor must know and does not block publishing
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record CompositionReadResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("baseline") BaselineView baseline,
        @JsonProperty("status") String status,
        @JsonProperty("composition_sha256") String compositionSha256,
        @JsonProperty("composition_canonical_sha256") String compositionCanonicalSha256,
        @JsonProperty("evaluation_sha256") String evaluationSha256,
        @JsonProperty("publishable") boolean publishable,
        @JsonProperty("v1_projection") V1ProjectionView v1Projection,
        @JsonProperty("selected_components") List<String> selectedComponents,
        @JsonProperty("components") List<ComponentView> components,
        @JsonProperty("diagnostics") List<CompositionDiagnostic> diagnostics,
        @JsonProperty("warnings") List<CompositionWarning> warnings) {

    /**
     * The revision the answer was read at; send it back as {@code expected_refs} when saving.
     * @param versionId the finalized ledger version
     * @param mainSha commit of main
     * @param testsSha commit of tests
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BaselineView(
            @JsonProperty("version_id") String versionId,
            @JsonProperty("main_sha") String mainSha,
            @JsonProperty("tests_sha") String testsSha) {
    }

    /**
     * One component.
     * @param id component id
     * @param technologyId catalog technology
     * @param runtimeRef approved runtime
     * @param function BACKEND or FRONTEND
     * @param mode execution mode
     * @param root directory of the component
     * @param tasks tasks
     * @param dependsOn dependencies
     * @param visibleTests visible tests
     * @param evaluation what the professor evaluates, without naming hidden tests
     * @param stackId web stack of the component, absent when it names none
     * @param displayName readable name the teacher gave the component, absent when it has none
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public record ComponentView(
            @JsonProperty("id") String id,
            @JsonProperty("technology_id") String technologyId,
            @JsonProperty("runtime_ref") String runtimeRef,
            @JsonProperty("function") String function,
            @JsonProperty("mode") String mode,
            @JsonProperty("root") String root,
            @JsonProperty("tasks") List<TaskView> tasks,
            @JsonProperty("depends_on") List<DependencyView> dependsOn,
            @JsonProperty("visible_tests") List<VisibleTestView> visibleTests,
            @JsonProperty("evaluation") EvaluationView evaluation,
            @JsonProperty("stack_id") String stackId,
            @JsonProperty("display_name") String displayName) {
    }

    /**
     * Task.
     * @param id task id
     * @param kind task kind
     */
    public record TaskView(@JsonProperty("id") String id, @JsonProperty("kind") String kind) {
    }

    /**
     * Dependency.
     * @param componentId target component
     * @param kind dependency kind
     * @param proxyPrefix proxy prefix of an HTTP dependency
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DependencyView(
            @JsonProperty("component_id") String componentId,
            @JsonProperty("kind") String kind,
            @JsonProperty("proxy_prefix") String proxyPrefix) {
    }

    /**
     * Visible test, which the student sees too.
     * @param id test id
     * @param task task that runs it
     * @param path path inside the component root
     */
    public record VisibleTestView(
            @JsonProperty("id") String id,
            @JsonProperty("task") String task,
            @JsonProperty("path") String path) {
    }

    /**
     * Evaluation of a component.
     * @param selected whether the professor selected it for evaluation
     * @param hiddenTestCount number of hidden tests, never their ids or paths
     */
    public record EvaluationView(
            @JsonProperty("selected") boolean selected,
            @JsonProperty("hidden_test_count") int hiddenTestCount) {
    }
}

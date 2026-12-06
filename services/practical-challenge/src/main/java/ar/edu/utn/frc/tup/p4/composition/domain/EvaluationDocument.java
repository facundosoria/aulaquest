package ar.edu.utn.frc.tup.p4.composition.domain;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The private evaluation side of a composition: which hidden tests belong to which component. It lives at
 * {@link #PATH} on the tests branch and refers to components of the public {@link CompositionDocument} by
 * id only, so it never repeats the topology and the topology never learns a hidden path.
 * @param compositionVersion always {@value CompositionDocument#VERSION}
 * @param selectedComponents ids of the components the professor chose to evaluate; the others are support
 *        components that run but are not graded. Absent means no explicit choice was made
 * @param components hidden tests per component
 */
@SuppressWarnings("PMD.CommentSize")
public record EvaluationDocument(
        @JsonProperty("composition_version") Integer compositionVersion,
        @JsonProperty("selected_components") List<String> selectedComponents,
        @JsonProperty("components") List<ComponentEvaluation> components) {

    /** Path of the document in the editor tree, next to {@code tests/grading.yml}. */
    public static final String PATH = "tests/composition-evaluation.json";

    /** Directory under which the hidden tests of a component live: this prefix, its id and a slash. */
    public static final String HIDDEN_ROOT = "tests/components/";

    /**
     * Hidden tests of one component.
     * @param componentId id of a public component
     * @param sourceRoot folder of the component inside the student repository, equal to its public {@code root}. It
     *        is what the Sandbox reads to grade each component in its own container, since it never sees the public
     *        composition. Absent in documents written before the field existed
     * @param hiddenTests its hidden tests
     */
    public record ComponentEvaluation(
            @JsonProperty("component_id") String componentId,
            @JsonProperty("source_root") String sourceRoot,
            @JsonProperty("hidden_tests") List<HiddenTest> hiddenTests) {
    }

    /**
     * A test the student cannot see.
     * @param id identity within the component
     * @param task id of the public TEST task that runs it
     * @param path editor path below the hidden root of the component
     */
    public record HiddenTest(
            @JsonProperty("id") String id,
            @JsonProperty("task") String task,
            @JsonProperty("path") String path) {
    }
}

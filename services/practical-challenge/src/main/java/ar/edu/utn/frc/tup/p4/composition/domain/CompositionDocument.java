package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The public, runnable topology of a challenge, version 2: what the tools of a student need to build and start
 * every component, and nothing about the private evaluation. It lives at {@link #PATH} on the student
 * branch. Hidden test references belong to {@link EvaluationDocument}, never here.
 * @param compositionVersion always {@value #VERSION}
 * @param catalogVersion version of the technology catalog the ids were chosen from
 * @param components the configured instances; the same technology and function may repeat
 */
@SuppressWarnings("PMD.CommentSize")
public record CompositionDocument(
        @JsonProperty("composition_version") Integer compositionVersion,
        @JsonProperty("catalog_version") Integer catalogVersion,
        @JsonProperty("components") List<Component> components) {

    /** The only version of this document. */
    public static final int VERSION = 2;

    /** Repository path of the document on the student branch. */
    public static final String PATH = ".tpi/composition.json";

    /**
     * One configured instance of a technology.
     * @param id stable identity, also the network alias of the instance
     * @param technologyId catalog id of the technology
     * @param runtimeRef approved runtime the server resolves for the technology
     * @param function logical function
     * @param mode how it runs
     * @param root repository directory that owns its files, {@code .} for the legacy primary project
     * @param tasks what can be done with it
     * @param dependsOn other instances it needs
     * @param tests tests the student can see
     * @param stackId optional id of the web stack of the stack contract this component runs as; absent for every
     *         component the contract does not describe, and then omitted from the written document
     * @param displayName optional human-readable name the student sees; stripped, an empty value is absent, and an
     *         absent value is omitted from the written document, so a document without it keeps its exact JSON
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public record Component(
            @JsonProperty("id") String id,
            @JsonProperty("technology_id") String technologyId,
            @JsonProperty("runtime_ref") String runtimeRef,
            @JsonProperty("function") ExecutionFunction function,
            @JsonProperty("mode") ExecutionMode mode,
            @JsonProperty("root") String root,
            @JsonProperty("tasks") List<Task> tasks,
            @JsonProperty("depends_on") List<Dependency> dependsOn,
            @JsonProperty("tests") List<VisibleTest> tests,
            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("stack_id") String stackId,
            @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty("display_name") String displayName) {

        /**
         * Normalizes the optional label: surrounding whitespace is stripped and an empty value becomes absent.
         * @param id stable identity
         * @param technologyId catalog id of the technology
         * @param runtimeRef approved runtime
         * @param function logical function
         * @param mode how it runs
         * @param root repository directory
         * @param tasks what can be done with it
         * @param dependsOn other instances it needs
         * @param tests tests the student can see
         * @param stackId optional web stack id
         * @param displayName optional human-readable name
         */
        public Component {
            displayName = normalizedLabel(displayName);
        }

        private static String normalizedLabel(String label) {
            return label == null || label.strip().isEmpty() ? null : label.strip();
        }
    }

    /**
     * A named action on a component.
     * @param id identity within the component
     * @param kind what it does
     */
    public record Task(
            @JsonProperty("id") String id,
            @JsonProperty("kind") TaskKind kind) {
    }

    /**
     * A dependency on another instance.
     * @param componentId the instance depended on
     * @param kind why
     * @param proxyPrefix for HTTP_API, the path prefix the dev server proxies to the target
     */
    public record Dependency(
            @JsonProperty("component_id") String componentId,
            @JsonProperty("kind") DependencyKind kind,
            @JsonProperty("proxy_prefix") String proxyPrefix) {
    }

    /**
     * A test the student can see, inside the component root.
     * @param id identity within the component
     * @param task id of the TEST task that runs it
     * @param path repository path of the test sources
     */
    public record VisibleTest(
            @JsonProperty("id") String id,
            @JsonProperty("task") String task,
            @JsonProperty("path") String path) {
    }
}

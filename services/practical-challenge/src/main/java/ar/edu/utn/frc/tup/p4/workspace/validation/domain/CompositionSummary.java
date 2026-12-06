package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * What the composition manifest of a template declares against what the repository holds. It carries hashes, counts
 * and folders; it never carries the content of either composition file.
 *
 * @param status {@code ABSENT} when the template has no manifest, {@code PRESENT} when it was read, {@code INVALID}
 *        when it exists but cannot be read as a composition
 * @param compositionSha256 SHA-256 of the stored bytes of the manifest
 * @param compositionCanonicalSha256 SHA-256 of its canonical form, equal for files that differ only in layout
 * @param evaluationSha256 SHA-256 of the stored bytes of the private evaluation
 * @param componentCount components the manifest declares
 * @param coveredProjects the projects of the repository some component declares
 * @param uncoveredProjects the projects of the repository no component declares
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record CompositionSummary(
        @JsonProperty("status") String status,
        @JsonProperty("composition_sha256") String compositionSha256,
        @JsonProperty("composition_canonical_sha256") String compositionCanonicalSha256,
        @JsonProperty("evaluation_sha256") String evaluationSha256,
        @JsonProperty("component_count") int componentCount,
        @JsonProperty("covered_projects") List<ProjectRef> coveredProjects,
        @JsonProperty("uncovered_projects") List<ProjectRef> uncoveredProjects) {

    /** The template has no composition manifest. */
    public static final String ABSENT = "ABSENT";

    /** The manifest was read. */
    public static final String PRESENT = "PRESENT";

    /** The manifest exists but cannot be read as a composition. */
    public static final String INVALID = "INVALID";

    /**
     * Copies the lists so the summary stays immutable.
     * @param status the state of the manifest
     * @param compositionSha256 hash of the stored manifest
     * @param compositionCanonicalSha256 hash of its canonical form
     * @param evaluationSha256 hash of the stored evaluation
     * @param componentCount components declared
     * @param coveredProjects projects some component declares
     * @param uncoveredProjects projects no component declares
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public CompositionSummary {
        coveredProjects = coveredProjects == null ? List.of() : List.copyOf(coveredProjects);
        uncoveredProjects = uncoveredProjects == null ? List.of() : List.copyOf(uncoveredProjects);
    }

    /**
     * A project of the repository.
     * @param root the folder that holds it, {@code .} for the root of the repository
     * @param technologyId catalog technology of the project
     */
    public record ProjectRef(
            @JsonProperty("root") String root,
            @JsonProperty("technology_id") String technologyId) {
    }
}

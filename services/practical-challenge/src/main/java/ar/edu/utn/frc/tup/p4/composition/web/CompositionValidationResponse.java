package ar.edu.utn.frc.tup.p4.composition.web;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionWarning;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The verdict on a draft. An invalid draft is still saved by the editor; the verdict only says what blocks
 * publishing. The answer never repeats the content of either file.
 * @param status VALID or INVALID
 * @param publishable whether this draft would pass the document gate; publication itself stays disabled
 * @param compositionSha256 SHA-256 of the submitted topology text, when it was readable
 * @param compositionCanonicalSha256 JCS hash of the topology, when it was readable
 * @param evaluationSha256 SHA-256 of the submitted evaluation text, when it was readable
 * @param v1Projection what the version 1 scalars can say, absent until the topology is valid
 * @param diagnostics every problem found
 * @param warnings what the professor must know and does not block publishing
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record CompositionValidationResponse(
        @JsonProperty("status") String status,
        @JsonProperty("publishable") boolean publishable,
        @JsonProperty("composition_sha256") String compositionSha256,
        @JsonProperty("composition_canonical_sha256") String compositionCanonicalSha256,
        @JsonProperty("evaluation_sha256") String evaluationSha256,
        @JsonProperty("v1_projection") V1ProjectionView v1Projection,
        @JsonProperty("diagnostics") List<CompositionDiagnostic> diagnostics,
        @JsonProperty("warnings") List<CompositionWarning> warnings) {

    /**
     * The version 1 projection of a valid topology.
     * @param compatible whether version 1 expresses it faithfully
     * @param language the language when compatible
     * @param frontendKind the frontend when compatible
     * @param executionFunction the function of standalone JavaScript when compatible
     * @param reason why not, absent when compatible
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record V1ProjectionView(
            @JsonProperty("compatible") boolean compatible,
            @JsonProperty("language") String language,
            @JsonProperty("frontend_kind") String frontendKind,
            @JsonProperty("execution_function") String executionFunction,
            @JsonProperty("reason") String reason) {
    }
}

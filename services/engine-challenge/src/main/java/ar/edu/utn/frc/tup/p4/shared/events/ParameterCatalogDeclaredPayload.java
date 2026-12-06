package ar.edu.utn.frc.tup.p4.shared.events;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;

/**
 * Payload carried by {@link ChallengeEventTypes#PARAMETER_CATALOG_DECLARED}
 * when {@code T03_CHALLENGES} publishes its dynamic parameter catalog snapshot.
 *
 * @param ownerMicroservice owning microservice identifier ({@code T03_CHALLENGES})
 * @param catalogVersion monotonically increasing catalog snapshot version
 * @param parameters complete list of declared dynamic parameters
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"owner_microservice", "catalog_version", "parameters"})
@SuppressWarnings("PMD.CommentSize")
public record ParameterCatalogDeclaredPayload(
        @JsonProperty("owner_microservice")
        String ownerMicroservice,
        @JsonProperty("catalog_version")
        int catalogVersion,
        @JsonProperty("parameters")
        List<DeclaredParameter> parameters) {
}

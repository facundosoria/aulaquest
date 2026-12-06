package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Payload of {@code PARAMETER_CATALOG_DECLARED}: the complete snapshot (not a delta) of the dynamic parameters
 * this service knows how to read. It is published on every startup and travels with the explicit Kafka key
 * {@code T05_PRACTICES}, equal to {@link #ownerMicroservice}.
 * @param ownerMicroservice always {@code T05_PRACTICES} ({@code owner_microservice})
 * @param catalogVersion increasing integer; the Backoffice ignores a version lower than or equal to the
 *        processed one ({@code catalog_version})
 * @param parameters the whole list, possibly empty
 */
@SuppressWarnings("PMD.CommentSize")
public record ParameterCatalogDeclaredPayload(
        @JsonProperty("owner_microservice") String ownerMicroservice,
        @JsonProperty("catalog_version") int catalogVersion,
        @JsonProperty("parameters") List<DeclaredParameter> parameters
) {
}

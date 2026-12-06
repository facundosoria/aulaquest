package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.List;

/**
 * Payload of {@code PARAMETER_CATALOG_DECLARED}, published on
 * {@code market.events} with the Kafka key {@code T09_MARKET}
 * (tpi-market#273, section 3). It is a full snapshot, never a delta: an empty
 * {@code parameters} list means Mercado offers none.
 *
 * @param ownerMicroservice {@code T09_MARKET}, equal to the Kafka key
 * @param catalogVersion increasing version of the list; Backoffice ignores a
 *     version lower than or equal to the last one it processed
 * @param parameters every parameter Mercado declares
 */
@JsonPropertyOrder({"owner_microservice", "catalog_version", "parameters"})
public record ParameterCatalogDeclaredPayloadDto(
        @JsonProperty("owner_microservice")
        String ownerMicroservice,
        @JsonProperty("catalog_version")
        int catalogVersion,
        @JsonProperty("parameters")
        List<DeclaredParameterDto> parameters
) {
}

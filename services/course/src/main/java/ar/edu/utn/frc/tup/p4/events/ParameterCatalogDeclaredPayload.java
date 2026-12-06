package ar.edu.utn.frc.tup.p4.events;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Complete snapshot of the parameters declared by one platform microservice.
 * @param ownerMicroservice platform identifier of the catalog owner
 * @param catalogVersion strictly increasing version of the complete snapshot
 * @param parameters full list of entries, possibly empty
 */
public record ParameterCatalogDeclaredPayload(
        @JsonProperty("owner_microservice") String ownerMicroservice,
        @JsonProperty("catalog_version") int catalogVersion,
        List<DeclaredParameter> parameters) {
}

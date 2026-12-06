package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Additive authoritative snapshot of the practical technology catalog.
 * @param catalogVersion contract version
 * @param technologies technology entries
 */
public record PracticalTechnologyCatalogResponse(
        @JsonProperty("catalog_version") int catalogVersion,
        @JsonProperty("technologies") List<PracticalTechnologyResponse> technologies) {
}

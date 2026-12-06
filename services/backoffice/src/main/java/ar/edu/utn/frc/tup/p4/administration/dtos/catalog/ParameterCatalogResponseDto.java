package ar.edu.utn.frc.tup.p4.administration.dtos.catalog;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Response containing the current catalog and its rejected entries. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ParameterCatalogResponseDto {
    /** Stores or describes @JsonProperty("owner_microservice"). */
    @JsonProperty("owner_microservice")
    private String ownerMicroservice;
    /** Stores or describes @JsonProperty("catalog_version"). */
    @JsonProperty("catalog_version")
    private Long catalogVersion;
    /** Stores or describes parameters. */
    private List<ParameterCapabilityDto> parameters;
    /** Stores or describes rejected. */
    private List<RejectedCatalogEntryDto> rejected;
}

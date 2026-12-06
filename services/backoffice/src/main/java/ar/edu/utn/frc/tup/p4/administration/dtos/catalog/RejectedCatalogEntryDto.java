package ar.edu.utn.frc.tup.p4.administration.dtos.catalog;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Describes why a catalog entry was rejected. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RejectedCatalogEntryDto {
    /** Stores or describes @JsonProperty("param_key"). */
    @JsonProperty("param_key")
    private String paramKey;
    /** Stores or describes code. */
    private String code;
}

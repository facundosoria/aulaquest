package ar.edu.utn.frc.tup.p4.community.forums.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * One cohort-scoped autocomplete suggestion.
 * @param id tag identifier
 * @param name canonical display name
 * @param normalizedName canonical lookup name
 * @param usageCount number of associated posts
 */
public record TagResponse(UUID id, String name,
        @JsonProperty("normalized_name") String normalizedName,
        @JsonProperty("usage_count") int usageCount) {
}

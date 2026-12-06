package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One page of the moderation history, newest first.
 *
 * @param items entries of the requested page
 * @param page zero-based page index
 * @param size requested page size
 * @param total entries of the cohort matching the filters
 */
public record ModerationAuditPageResponse(
        @JsonProperty("items") List<ModerationAuditItemResponse> items,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total
) {
}

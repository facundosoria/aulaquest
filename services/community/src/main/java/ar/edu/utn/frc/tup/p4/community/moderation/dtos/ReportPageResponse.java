package ar.edu.utn.frc.tup.p4.community.moderation.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * One page of the moderation tray.
 *
 * @param items reports of the requested page
 * @param page zero-based page index
 * @param size requested page size
 * @param total reports of the cohort in the requested status
 */
public record ReportPageResponse(
        @JsonProperty("items") List<ReportItemResponse> items,
        @JsonProperty("page") int page,
        @JsonProperty("size") int size,
        @JsonProperty("total") long total
) {
}

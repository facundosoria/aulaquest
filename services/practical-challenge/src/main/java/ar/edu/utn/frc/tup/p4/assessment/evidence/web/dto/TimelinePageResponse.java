package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * A page of the timeline on the wire (CON-502).
 *
 * @param items the items of the page
 * @param nextCursor the opaque cursor of the next page, or null when there is none
 */
public record TimelinePageResponse(List<TimelineItemResponse> items,
        @JsonProperty("next_cursor") String nextCursor) {

    /**
     * Maps the domain page to the wire response.
     * @param page the domain page
     * @return the wire response
     */
    public static TimelinePageResponse from(TimelinePage page) {
        return new TimelinePageResponse(page.items().stream().map(TimelineItemResponse::from).toList(),
                page.nextCursor());
    }
}

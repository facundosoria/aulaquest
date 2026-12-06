package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineItem;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One timeline item on the wire (CON-502). Shared with the payload endpoint (#6437).
 *
 * @param eventId the event
 * @param sessionId the session
 * @param type the event type
 * @param serverTs the server timestamp
 * @param clientTs the client timestamp
 * @param confidence the projected confidence label
 * @param confidenceExplanation the one meaning the panel shows for the label
 * @param confidenceReferences the server facts that support a corroboration
 * @param source the event source
 * @param summary the one-line summary
 * @param payloadAvailable whether a payload is stored and not erased
 * @param payloadErased whether the payload was erased
 * @param flagCodes the codes of the flags that reference this event
 * @param preview the bounded identity of the fact, for the list
 */
@SuppressWarnings("PMD.CommentSize")
public record TimelineItemResponse(
        @JsonProperty("event_id") UUID eventId,
        @JsonProperty("session_id") UUID sessionId,
        String type,
        @JsonProperty("server_ts") Instant serverTs,
        @JsonProperty("client_ts") Instant clientTs,
        String confidence,
        @JsonProperty("confidence_explanation") String confidenceExplanation,
        @JsonProperty("confidence_references") List<UUID> confidenceReferences,
        String source,
        String summary,
        @JsonProperty("payload_available") boolean payloadAvailable,
        @JsonProperty("payload_erased") boolean payloadErased,
        @JsonProperty("flag_codes") List<String> flagCodes,
        TimelinePreviewResponse preview) {

    /**
     * Maps the domain item to the wire response.
     * @param item the domain item
     * @return the wire response
     */
    public static TimelineItemResponse from(TimelineItem item) {
        return new TimelineItemResponse(item.eventId(), item.sessionId(), item.type(), item.serverTs(),
                item.clientTs(), item.confidence(), item.confidenceExplanation(), item.confidenceReferences(),
                item.source(), item.summary(), item.payloadAvailable(), item.payloadErased(),
                item.flagCodes(), TimelinePreviewResponse.from(item.preview()));
    }
}

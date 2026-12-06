package ar.edu.utn.frc.tup.p4.events.kafka;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Payload of the event fired exactly once, the first time a professor's
 * practical challenge content (profile, base scenario and test cases) is
 * persisted. It is never re-fired on later edits of that content. Confirmed
 * with the Engine (Tema 03): the payload is minimal by design, carrying only
 * what a consumer needs to react, never the profile, scenario or test case
 * data itself.
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PracticalContentPersistedPayload {

    /**
     * Id of the challenge the content belongs to.
     */
    @JsonProperty("challenge_id")
    private String challengeId;

    /**
     * Id of the content version persisted. This service models the
     * challenge content as files versioned by Git commits, not as a separate
     * entity with its own id, so the commit sha that first completed the
     * content is used here.
     */
    @JsonProperty("content_id")
    private String contentId;
}

package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/**
 * Opening date of a challenge, for the author who edits it. It is not part of the catalog
 * contract, which other services consume.
 *
 * @param opensAt instant from which attempts may be opened, or null when it opens as soon as it is published
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeOpeningResponse(
        @JsonProperty("opens_at")
        LocalDateTime opensAt) {
}

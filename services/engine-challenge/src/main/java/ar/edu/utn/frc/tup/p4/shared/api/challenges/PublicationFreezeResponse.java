package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Outcome of a practical publication freeze.
 *
 * @param status journal state; only CONFIRMED allows publishing the draft
 * @param publicationId opaque publication identity, null unless CONFIRMED
 * @param publicationRevision opaque Practical revision, null unless CONFIRMED
 * @param diagnostics peer diagnostics, empty when none
 */
public record PublicationFreezeResponse(
        String status,
        @JsonProperty("publication_id")
        String publicationId,
        @JsonProperty("publication_revision")
        String publicationRevision,
        List<String> diagnostics) {
}

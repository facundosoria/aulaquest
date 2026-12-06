package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * The written mark a professor submits.
 *
 * @param motive what was determined
 * @param severity how much it weighs
 * @param rationale the written argument, required
 * @param evidenceEventIds the cited facts
 * @param confirm whether it is affirmed at creation
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateReviewMarkRequest(String motive, String severity, String rationale,
        @JsonProperty("evidence_event_ids") List<UUID> evidenceEventIds, boolean confirm) {
}

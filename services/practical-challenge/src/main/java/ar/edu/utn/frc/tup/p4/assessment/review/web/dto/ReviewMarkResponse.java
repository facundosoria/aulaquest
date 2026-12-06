package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One review mark on the teacher side: the whole record, including the cited facts and who
 * signed it, so the professor can explain and revisit the decision.
 *
 * @param markId the mark
 * @param motive what was determined
 * @param severity how much it weighs
 * @param state where the review stands
 * @param rationale the written argument
 * @param evidenceEventIds the cited facts
 * @param createdBy the professor who wrote it
 * @param createdAt when it was written
 * @param confirmedAt when it was affirmed, or null
 */
@SuppressWarnings("PMD.CommentSize")
public record ReviewMarkResponse(@JsonProperty("mark_id") UUID markId, String motive, String severity,
        String state, String rationale, @JsonProperty("evidence_event_ids") List<UUID> evidenceEventIds,
        @JsonProperty("created_by") String createdBy, @JsonProperty("created_at") Instant createdAt,
        @JsonProperty("confirmed_at") Instant confirmedAt) {

    /**
     * Maps the domain mark to the teacher response.
     * @param mark the mark
     * @return the response
     */
    public static ReviewMarkResponse from(AttemptReviewMark mark) {
        return new ReviewMarkResponse(mark.markId(), mark.motive().name(), mark.severity().name(),
                mark.state().name(), mark.rationale(), mark.evidenceEventIds(), mark.createdBy(),
                mark.createdAt(), mark.confirmedAt());
    }
}

package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;

import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.UUID;

/**
 * A flag on the wire (CON-501). The code stays a String: an unknown code must render
 * verbatim on the client.
 *
 * @param code the flag code
 * @param severity the severity, always REVIEW
 * @param category REVIEW_SIGNAL, EVIDENCE_INTEGRITY or TECHNICAL_NOTE
 * @param evidenceEventIds the events the flag refers to
 * @param detail the code-specific detail
 */
@SuppressWarnings("PMD.CommentSize")
public record TimelineFlagResponse(String code, String severity, String category,
        @JsonProperty("evidence_event_ids") List<UUID> evidenceEventIds, JsonNode detail) {

    /**
     * Maps the domain flag to the wire response.
     * @param flag the domain flag
     * @return the wire response
     */
    public static TimelineFlagResponse from(TimelineFlag flag) {
        return new TimelineFlagResponse(flag.code(), flag.severity(), flag.category(), flag.evidenceEventIds(), flag.detail());
    }
}

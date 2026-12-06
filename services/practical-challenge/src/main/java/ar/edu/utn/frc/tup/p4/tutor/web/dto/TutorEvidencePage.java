package ar.edu.utn.frc.tup.p4.tutor.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.UUID;

/**
 * Evidence page, independently of the authoritative LLM conversation history.
 * @param items retained questions and outcomes
 * @param nextCursor last returned identifier when another page exists
 */
public record TutorEvidencePage(List<TutorEvidenceItem> items,
        @JsonProperty("next_cursor") UUID nextCursor) {
}

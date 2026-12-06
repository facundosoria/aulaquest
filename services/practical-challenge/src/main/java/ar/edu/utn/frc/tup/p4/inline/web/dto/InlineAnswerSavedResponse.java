package ar.edu.utn.frc.tup.p4.inline.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Outcome of an autosave.
 * @param revision the revision of the stored answer
 * @param savedAt the instant of the save
 */
public record InlineAnswerSavedResponse(
        @JsonProperty("revision") int revision,
        @JsonProperty("saved_at") Instant savedAt) {
}

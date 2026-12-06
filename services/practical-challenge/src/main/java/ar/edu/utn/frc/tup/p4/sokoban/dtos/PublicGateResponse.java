package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * A gate as the student sees it: never the patterns nor their messages.
 * @param id the gate identifier
 * @param row the zero-based row
 * @param col the zero-based column
 * @param topic short subject
 * @param description statement of the snippet
 */
public record PublicGateResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("row") int row,
        @JsonProperty("col") int col,
        @JsonProperty("topic") String topic,
        @JsonProperty("description") String description) {
}

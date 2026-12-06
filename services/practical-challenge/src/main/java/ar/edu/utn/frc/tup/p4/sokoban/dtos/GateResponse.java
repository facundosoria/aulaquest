package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * A gate as the professor reads it back, including the patterns.
 * @param id the gate identifier
 * @param row the zero-based row
 * @param col the zero-based column
 * @param topic short subject shown to the student
 * @param description statement of the snippet
 * @param checks patterns that must all match
 */
@SuppressWarnings("PMD.CommentSize")
public record GateResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("row") int row,
        @JsonProperty("col") int col,
        @JsonProperty("topic") String topic,
        @JsonProperty("description") String description,
        @JsonProperty("checks") List<GateCheckDto> checks) {
}

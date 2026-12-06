package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * A gate of the level sent by the professor.
 * @param row the zero-based row
 * @param col the zero-based column
 * @param topic short subject shown to the student
 * @param description statement of the snippet
 * @param checks patterns that must all match
 */
public record GateRequest(
        @JsonProperty("row") Integer row,
        @JsonProperty("col") Integer col,
        @JsonProperty("topic") String topic,
        @JsonProperty("description") String description,
        @JsonProperty("checks") List<GateCheckDto> checks) {
}

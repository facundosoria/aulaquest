package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A pattern requirement of a gate, visible to the professor only.
 * @param pattern the regular expression the snippet must contain
 * @param missingMessage what the student is told when it is missing
 */
public record GateCheckDto(
        @JsonProperty("pattern") String pattern,
        @JsonProperty("missing_message") String missingMessage) {
}

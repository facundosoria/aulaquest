package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Response carrying the number of section availability events queued downstream.
 *
 * @param replayedSections count of published section availability events
 */
public record SectionAvailabilityReplayResponseDto(
        @JsonProperty("replayed_sections") int replayedSections) {
}

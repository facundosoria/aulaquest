package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The complete level for the creator professor, including the gate patterns so that it can be edited.
 * @param id the level identifier
 * @param challengeId the challenge the level belongs to
 * @param gridWidth number of columns
 * @param gridHeight number of rows
 * @param walls the wall cells
 * @param playerStart the initial player cell
 * @param boxStart the initial box cell
 * @param goal the cell the box must reach
 * @param gates the gates with their patterns
 * @param updatedAt when the level was last replaced
 */
@SuppressWarnings("PMD.CommentSize")
public record SokobanLevelResponse(
        @JsonProperty("id") UUID id,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("grid_width") int gridWidth,
        @JsonProperty("grid_height") int gridHeight,
        @JsonProperty("walls") List<CellDto> walls,
        @JsonProperty("player_start") CellDto playerStart,
        @JsonProperty("box_start") CellDto boxStart,
        @JsonProperty("goal") CellDto goal,
        @JsonProperty("gates") List<GateResponse> gates,
        @JsonProperty("updated_at") Instant updatedAt) {
}

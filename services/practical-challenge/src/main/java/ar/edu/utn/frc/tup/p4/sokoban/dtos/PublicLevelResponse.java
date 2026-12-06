package ar.edu.utn.frc.tup.p4.sokoban.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The level as the student sees it, without any pattern or missing message.
 * @param challengeId the challenge the level belongs to
 * @param gridWidth number of columns
 * @param gridHeight number of rows
 * @param walls the wall cells
 * @param playerStart the initial player cell
 * @param boxStart the initial box cell
 * @param goal the cell the box must reach
 * @param gates the gates with topic and description only
 */
@SuppressWarnings("PMD.CommentSize")
public record PublicLevelResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("grid_width") int gridWidth,
        @JsonProperty("grid_height") int gridHeight,
        @JsonProperty("walls") List<CellDto> walls,
        @JsonProperty("player_start") CellDto playerStart,
        @JsonProperty("box_start") CellDto boxStart,
        @JsonProperty("goal") CellDto goal,
        @JsonProperty("gates") List<PublicGateResponse> gates) {
}

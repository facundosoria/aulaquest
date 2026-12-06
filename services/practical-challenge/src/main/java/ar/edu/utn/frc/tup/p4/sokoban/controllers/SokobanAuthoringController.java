package ar.edu.utn.frc.tup.p4.sokoban.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.SokobanLevelResponse;
import ar.edu.utn.frc.tup.p4.sokoban.services.SokobanAuthoringService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Level authoring of the Sokoban "code gates" challenge, for the professor who created the challenge.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challenge_id}/sokoban")
@RequirePerson
@RequirePermission(value = "practical-challenge.sokoban-authoring.read", legacyRoles = {"PROFESSOR"})
@RequiredArgsConstructor
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Invalid level",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "403", description = "PROFESSOR role required",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "404", description = "Challenge missing, owned by another professor, or "
                + "level not configured", content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
@SuppressWarnings("PMD.CommentSize")
public class SokobanAuthoringController {

    /** Level authoring use cases. */
    private final SokobanAuthoringService service;

    /**
     * Creates or replaces the whole level.
     * @param challengeId the challenge identifier
     * @param request the level
     * @param callerId the professor, from the gateway header
     * @return the stored level
     */
    @RequirePerson
    @RequirePermission(value = "practical-challenge.sokoban-level.write", legacyRoles = {"PROFESSOR"})
    @PutMapping("/level")
    @Operation(summary = "Create or replace the Sokoban level", description = "Creator professor only. Replaces "
            + "grid, walls, positions and gates, and discards the progress of every student. Only the structure is "
            + "validated: solvability is not checked.")
    public SokobanLevelResponse replace(@PathVariable("challenge_id") String challengeId,
            @RequestBody SokobanLevelRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.replace(challengeId, callerId, request);
    }

    /**
     * Reads the complete level, patterns included.
     * @param challengeId the challenge identifier
     * @param callerId the professor, from the gateway header
     * @return the stored level
     */
    @GetMapping("/level")
    @Operation(summary = "Read the complete Sokoban level", description = "Creator professor only. Includes the "
            + "gate patterns and messages so that the level can be edited.")
    public SokobanLevelResponse read(@PathVariable("challenge_id") String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        return service.read(challengeId, callerId);
    }
}

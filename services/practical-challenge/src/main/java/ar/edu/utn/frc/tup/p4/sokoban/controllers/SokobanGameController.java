package ar.edu.utn.frc.tup.p4.sokoban.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.AttemptStateResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateAttemptRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.GateAttemptResponse;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.MoveRequest;
import ar.edu.utn.frc.tup.p4.sokoban.dtos.PublicLevelResponse;
import ar.edu.utn.frc.tup.p4.sokoban.services.SokobanGameService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Sokoban "code gates" game from the student side: the server decides every move.
 */
@RestController
@RequestMapping("${app.api.private-path}/challenges/{challenge_id}/sokoban")
@RequirePerson
@RequirePermission(value = "practical-challenge.sokoban.read",
        legacyRoles = {SokobanGameController.STUDENT_ROLE})
@RequiredArgsConstructor
@ApiResponses({
        @ApiResponse(responseCode = "400", description = "Invalid direction or snippet",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "403", description = "STUDENT role required",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "404", description = "Challenge, level, gate or attempt not found",
                content = @Content(schema = @Schema(implementation = ErrorApi.class))),
        @ApiResponse(responseCode = "409", description = "The direction does not reach the gate",
                content = @Content(schema = @Schema(implementation = ErrorApi.class)))})
@SuppressWarnings("PMD.CommentSize")
public class SokobanGameController {

    /** Name of the challenge path variable. */
    private static final String CHALLENGE_ID = "challenge_id";
    /** Legacy role accepted while authorization is off or in shadow mode. */
    static final String STUDENT_ROLE = "STUDENT";
    /** Catalog permission for student move actions. */
    private static final String SOKOBAN_MOVE_WRITE_PERMISSION = "practical-challenge.sokoban-move.write";

    /** Game use cases. */
    private final SokobanGameService service;

    /**
     * Returns the level without patterns.
     * @param challengeId the challenge identifier
     * @return the public level
     */
    @GetMapping("/level/public")
    @Operation(summary = "Read the public Sokoban level", description = "Never includes patterns nor missing "
            + "messages, only topic and description of each gate.")
    public PublicLevelResponse publicLevel(@PathVariable(CHALLENGE_ID) String challengeId) {
        return service.publicLevel(challengeId);
    }

    /**
     * Starts the attempt, or returns the existing one without resetting it.
     * @param challengeId the challenge identifier
     * @param studentId the student, from the gateway header
     * @return the state
     */
    @RequirePerson
    @RequirePermission(value = SOKOBAN_MOVE_WRITE_PERMISSION, legacyRoles = {STUDENT_ROLE})
    @PostMapping("/attempt/start")
    @Operation(summary = "Start the Sokoban attempt", description = "Idempotent: an existing attempt is returned "
            + "as it is.")
    public AttemptStateResponse start(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String studentId) {
        return service.start(challengeId, studentId);
    }

    /**
     * Returns the current state.
     * @param challengeId the challenge identifier
     * @param studentId the student, from the gateway header
     * @return the state, with the informative score
     */
    @GetMapping("/attempt")
    @Operation(summary = "Read the Sokoban attempt", description = "The score is informative and is not connected "
            + "to the grading flow.")
    public AttemptStateResponse state(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String studentId) {
        return service.state(challengeId, studentId);
    }

    /**
     * Applies one step.
     * @param challengeId the challenge identifier
     * @param request the direction
     * @param studentId the student, from the gateway header
     * @return the resulting state, with the blocking gate when a locked gate stopped the move
     */
    @RequirePerson
    @RequirePermission(value = SOKOBAN_MOVE_WRITE_PERMISSION, legacyRoles = {STUDENT_ROLE})
    @PostMapping("/attempt/move")
    @Operation(summary = "Move the player", description = "A wall or a locked gate leave the state unchanged and "
            + "are not errors; a locked gate is returned in blocked_by_gate.")
    public AttemptStateResponse move(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestBody MoveRequest request, @RequestHeader(IdentityHeaders.USER_ID) String studentId) {
        return service.move(challengeId, studentId, request);
    }

    /**
     * Tries to open a gate.
     * @param challengeId the challenge identifier
     * @param gateId the gate identifier
     * @param request the snippet and the direction towards the gate
     * @param studentId the student, from the gateway header
     * @return the outcome of the attempt
     */
    @RequirePerson
    @RequirePermission(value = SOKOBAN_MOVE_WRITE_PERMISSION, legacyRoles = {STUDENT_ROLE})
    @PostMapping("/attempt/gates/{gate_id}/attempt")
    @Operation(summary = "Attempt a gate", description = "The server checks that moving in the given direction "
            + "lands on this gate. A failed attempt only reports what is missing.")
    public GateAttemptResponse attemptGate(@PathVariable(CHALLENGE_ID) String challengeId,
            @PathVariable("gate_id") String gateId, @RequestBody GateAttemptRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String studentId) {
        return service.attemptGate(challengeId, studentId, gateId, request);
    }

    /**
     * Returns the student to the initial layout.
     * @param challengeId the challenge identifier
     * @param studentId the student, from the gateway header
     * @return the reset state
     */
    @RequirePerson
    @RequirePermission(value = SOKOBAN_MOVE_WRITE_PERMISSION, legacyRoles = {STUDENT_ROLE})
    @PostMapping("/attempt/reset")
    @Operation(summary = "Reset the Sokoban attempt")
    public AttemptStateResponse reset(@PathVariable(CHALLENGE_ID) String challengeId,
            @RequestHeader(IdentityHeaders.USER_ID) String studentId) {
        return service.reset(challengeId, studentId);
    }
}

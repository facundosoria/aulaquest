package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCopyService;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal endpoint Motor calls to copy a practical challenge into another
 * challenge. It is service-only: a person token never reaches it, and the
 * copy is attributed to the professor Motor names in the body.
 */
@RestController
@RequestMapping("${app.api.private-path}/internal/challenge-copies")
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ChallengeCopyController {

    /** Copy use cases. */
    private final PracticalChallengeCopyService service;

    /**
     * Copies a READY practical challenge into a new repository for the
     * destination challenge. A replay of the same destination answers the
     * original repository; a different body on the same destination conflicts.
     * @param request the source, destination, revision and attribution
     * @return the new repository and its provenance, 201 when created or 200 on replay
     */
    @Operation(
            summary = "Copy a practical challenge into another challenge",
            description = "Creates a new Git repository for the destination challenge with the public template, "
                    + "the private tests and the reference solution of the source revision. It never copies "
                    + "attempts, progress, drafts, evaluations or comments, and never touches the source repository. "
                    + "Requires the MS role and the practical-challenge.challenge-copy.write scope; "
                    + "the source must belong to the organization of the service token.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "The copy was produced",
                    content = @Content(schema = @Schema(implementation = ChallengeCopyResponse.class))),
            @ApiResponse(responseCode = "200", description = "Replay of the same destination",
                    content = @Content(schema = @Schema(implementation = ChallengeCopyResponse.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request or source revision",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "The source challenge does not exist",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "The source is not ready, the revision moved, the "
                    + "destination already has content, or the same key was used with another body",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "The Git provider is not available",
                    content = @Content(mediaType = "application/problem+json",
                            schema = @Schema(implementation = ErrorApi.class)))
    })
    @PreAuthorize("hasRole('MS') and hasAuthority('practical-challenge.challenge-copy.write')")
    @RequirePermission(value = "practical-challenge.challenge-copy.write",
            serviceScopes = {"practical-challenge.challenge-copy.write"})
    @PostMapping
    public ResponseEntity<ChallengeCopyResponse> copy(@Valid @RequestBody ChallengeCopyRequest request) {
        PracticalChallengeCopyService.CopyResult result = service.copy(request);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.response());
    }
}

package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.config.RequirePerson;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.SubmitResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceSyncRequest;

import lombok.RequiredArgsConstructor;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Final submission of an attempt: stores the student's solution in their Git
 * repository, freezes the attempt as submitted, and dispatches it to the
 * engine's (mocked) sandbox evaluation. An attempt can be submitted only
 * once, and only by its owner.
 */
@RestController
@RequestMapping("${app.api.private-path}/attempts")
@RequiredArgsConstructor
public class SubmitController {

    /**
     * Submission orchestrator.
     */
    private final SubmitService service;

    /**
     * Submits an attempt: commits, freezes, then evaluates it.
     * @param attemptId the attempt id
     * @param request the files sent by the editor
     * @param callerId the id of the calling student, from the gateway header
     * @return the outcome of the submission
     */
    @Operation(
            summary = "Submit an attempt's solution",
            description = "Commits the delivered files to the attempt's Git repository, freezes the "
                    + "attempt as submitted, and hands it to the engine's evaluation pipeline (mocked "
                    + "sandbox dispatch). An attempt can only be submitted once, and only by its owner. "
                    + "A sandbox that cannot be reached does not fail this call: the evaluation comes "
                    + "back PARTIAL_PENDING instead. Requires the STUDENT role")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Successful operation",
                    content = @Content(schema = @Schema(implementation = SubmitResponse.class))),
            @ApiResponse(
                    responseCode = "400",
                    description = "Invalid data",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "The caller is not the owner of the attempt",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "The attempt does not exist",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "The attempt was already submitted",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(
                    responseCode = "500",
                    description = "Internal Server Error",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @RequirePerson
    @RequirePermission(value = "practical-challenge.attempt.write", legacyRoles = {"STUDENT"})
    @PostMapping("/{attemptId}/submit")
    public SubmitResponse submit(@PathVariable String attemptId,
            @Valid @RequestBody WorkspaceSyncRequest request,
            @RequestHeader(IdentityHeaders.USER_ID) String callerId) {
        List<WorkspaceFile> files = request.files().stream()
                .map(payload -> new WorkspaceFile(payload.path(), payload.content()))
                .toList();
        return service.submit(attemptId, callerId, files);
    }
}

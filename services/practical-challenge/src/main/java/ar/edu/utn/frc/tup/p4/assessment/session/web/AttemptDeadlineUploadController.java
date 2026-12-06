package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.DeadlineUploadRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.DeadlineUploadResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public route a paired desktop calls at the academic deadline to reserve the commit it sealed (SES-019),
 * authenticated by the session token with the {@code SUBMIT} scope and by the signature of the device of the
 * current session. The body names the commit, which is what makes this proof different from the submit
 * proof; the reservation grants no Git write.
 */
@Tag(name = "Assessment sessions (public)", description = "Pairing of the desktop app with an attempt")
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/deadline-upload")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptDeadlineUploadController {

    /** Contract version check. */
    private final ContractVersionPolicy contractVersions;

    /** Deadline upload use case. */
    private final DeadlineUploadService service;

    /**
     * Reserves the commit the desktop sealed at the deadline of its attempt.
     * @param attemptId the attempt, which must be the one of the session
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @param principal the session the token filter authenticated
     * @param request the session of the app, its sealed commit and its device signature
     * @return the reserved commit and the end of its upload window
     */
    @Operation(summary = "Reserve the commit the desktop sealed at the deadline",
            description = "Reserves one immutable (attempt, session, commit) between the academic deadline and "
                    + "the end of the upload window, and answers its opaque upload_id and upload_until. A replay "
                    + "of the same request answers the same claim; a second commit, a replaced or revoked "
                    + "session, another attempt, an ineligible attempt or a request outside the window is "
                    + "refused. Needs the SUBMIT scope and a fresh Ed25519 signature of the paired device over "
                    + "\"tpi-assessment-deadline-upload\\n\" + attempt_id + \"\\n\" + session_id + \"\\n\" + "
                    + "commit_sha + \"\\n\" + signed_at, so a submit proof or another sha cannot be replayed. "
                    + "The claim grants no Git write; the Git relay checks it at the write.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Commit reserved by this call or earlier",
                    content = @Content(schema = @Schema(implementation = DeadlineUploadResponse.class))),
            @ApiResponse(responseCode = "400", description = "Unsupported contract version "
                    + "(unsupported-contract-version), or a missing or malformed session_id, commit_sha, "
                    + "signed_at or signature (validation)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Token missing, unknown, revoked or expired; the "
                    + "named session is not the current one (session-revoked with its reason, or session-expired); "
                    + "or the signature is stale or not made with the current session's key (signature-invalid)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "The attempt is not the one of the session, or the "
                    + "session lacks the SUBMIT scope (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "Nothing may be reserved: the feature is off or the "
                    + "attempt does not qualify, the request is outside the window, or another commit or session "
                    + "already holds the claim (deadline-upload-refused with its reason); nothing was reserved",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Environment disabled (assessment-disabled); nothing "
                    + "was reserved",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public DeadlineUploadResponse claimFromDesktop(@PathVariable String attemptId,
            @RequestHeader(value = PublicSessionController.CONTRACT_HEADER, required = false) String contractVersion,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal,
            @RequestBody(required = false) DeadlineUploadRequest request) {
        contractVersions.require(contractVersion);
        DeadlineUploadRequest proof = request == null
                ? new DeadlineUploadRequest(null, null, null, null) : request;
        return DeadlineUploadResponse.from(service.claim(principal, attemptId, proof.sessionId(),
                proof.commitSha(), proof.signedAt(), proof.signature()));
    }
}

package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentSubmitService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SubmitSignatureVerifier;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentSubmitResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SubmitRequest;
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
 * Public route the desktop app calls to submit its attempt (CON-208), authenticated by
 * the session token with the {@code SUBMIT} scope and by the signature of the device of
 * the current session (S3-HU16). The body carries only that proof: the head to freeze is
 * read by the server from the delivery branch, never taken from the client.
 */
@Tag(name = "Assessment sessions (public)", description = "Pairing of the desktop app with an attempt")
@RestController
@RequestMapping("${app.api.private-path}/assessment/attempts/{attemptId}/submit")
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptSubmitController {

    /** Contract version check. */
    private final ContractVersionPolicy contractVersions;

    /** Submit use case. */
    private final AssessmentSubmitService service;

    /** Proves the submit comes from the device of the current session. */
    private final SubmitSignatureVerifier signatures;

    /**
     * Freezes the attempt on the server-resolved head and hands the frozen tree to the Sandbox.
     * @param attemptId the attempt, which must be the one of the session
     * @param contractVersion the contract version the app speaks, {@code MAJOR.MINOR}
     * @param principal the session the token filter authenticated
     * @param request the session of the app and its device signature
     * @return the freeze of the attempt
     */
    @Operation(summary = "Submit the attempt",
            description = "Freezes the attempt on the head of its delivery branch (resolved by the server, never "
                    + "sent by the client), publishes the finalization and hands the frozen tree to the Sandbox. "
                    + "Idempotent: when the attempt is already frozen it answers 200 with the existing freeze and "
                    + "already_frozen=true, and nothing is published or dispatched again. Needs the SUBMIT scope "
                    + "and stays honoured during the flush grace after the freeze. The body names the session of "
                    + "the app and carries a fresh Ed25519 signature of its paired device over "
                    + "\"tpi-assessment-submit\\n\" + session_id + \"\\n\" + signed_at; only the current session "
                    + "of the attempt may submit, so a device replaced by a new pairing cannot (S3-HU16).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Attempt frozen by this call or earlier",
                    content = @Content(schema = @Schema(implementation = AssessmentSubmitResponse.class))),
            @ApiResponse(responseCode = "400", description = "Unsupported contract version "
                    + "(unsupported-contract-version), or a missing or malformed session_id, signed_at or "
                    + "signature (validation)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Token missing, unknown, revoked or expired; the "
                    + "named session is not the current one (session-revoked with its reason, or session-expired); "
                    + "or the signature is stale or not made with the current session's key (signature-invalid)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "403", description = "The attempt is not the one of the session, or the "
                    + "session lacks the SUBMIT scope (access-denied)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409", description = "The delivery branch has no commit "
                    + "(submission-head-unavailable)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "413", description = "The delivery is beyond the bounds of the Sandbox "
                    + "hand-over (submission-too-large)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503", description = "Environment disabled (assessment-disabled) or the "
                    + "Git provider is unavailable; nothing was frozen, retry",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    public AssessmentSubmitResponse submitFromDesktop(@PathVariable String attemptId,
            @RequestHeader(value = PublicSessionController.CONTRACT_HEADER, required = false) String contractVersion,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal,
            @RequestBody(required = false) SubmitRequest request) {
        contractVersions.require(contractVersion);
        SubmitRequest proof = request == null ? new SubmitRequest(null, null, null) : request;
        signatures.verify(principal, proof.sessionId(), proof.signedAt(), proof.signature());
        return AssessmentSubmitResponse.from(service.submit(principal, attemptId));
    }
}

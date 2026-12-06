package ar.edu.utn.frc.tup.p4.assessment.stacklayer.web;

import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.ChallengeStackLayerBuildService;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerBuildJob;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * Work queue of the toolchain layer builders (microVM guest, Mac). A builder is another service: it claims
 * a challenge whose template commit has no layers, builds them into the stack-layer volume and reports
 * back. Requires the MS role.
 */
@Tag(name = "Stack layer builds", description = "Toolchain layer builds of the challenges, for the build workers")
@RestController
@RequestMapping("${app.api.private-path}/stack-layer-builds")
@RequiredArgsConstructor
@PreAuthorize("hasRole('MS')")
@SuppressWarnings("PMD.CommentSize")
public class StackLayerBuildController {

    /** Maximum manifest size in bytes. */
    private static final int MAX_MANIFEST_BYTES = 1048576;

    /** Build queue. */
    private final ChallengeStackLayerBuildService builds;

    /**
     * The result a worker reports.
     * @param claimToken the token of its claim
     * @param commitSha the commit it built
     * @param arches the architectures it built (aarch64, x86_64)
     */
    public record CompleteRequest(@JsonProperty("claim_token") String claimToken,
            @JsonProperty("commit_sha") String commitSha, @JsonProperty("arches") List<String> arches) {
    }

    /**
     * A failure a worker reports.
     * @param claimToken the token of its claim
     * @param error what went wrong
     */
    public record FailRequest(@JsonProperty("claim_token") String claimToken, @JsonProperty("error") String error) {
    }

    /**
     * The build state of a challenge.
     * @param challengeId the challenge
     * @param state BUILDING, READY or FAILED
     * @param commitSha the commit of the current or last build
     * @param builtCommitSha the commit whose layers are published, or null
     * @param attempts failed builds of the commit
     * @param error the last failure, or null
     * @param updatedAt the last change
     */
    public record StatusResponse(@JsonProperty("challenge_id") String challengeId, @JsonProperty("state") String state,
            @JsonProperty("commit_sha") String commitSha, @JsonProperty("built_commit_sha") String builtCommitSha,
            @JsonProperty("attempts") int attempts, @JsonProperty("error") String error,
            @JsonProperty("updated_at") Instant updatedAt) {
    }

    /**
     * Claims the next challenge to build.
     * @return 200 with the build, or 204 when nothing needs a build
     */
    @Operation(summary = "Claim the next stack layer build",
            description = "Hands out a challenge whose template commit has no published layers, with a lease.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The build the worker now holds"),
            @ApiResponse(responseCode = "204", description = "Nothing to build")
    })
    @PostMapping("/claim")
    public ResponseEntity<StackLayerBuildJob> claim() {
        return builds.claim().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Records a finished build; its layers must already be in the volume.
     * @param challengeId the challenge
     * @param request the claim, commit and architectures
     * @return 204, or 409 when the claim is no longer held or a layer is missing
     */
    @Operation(summary = "Complete a stack layer build")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "The layers of the commit are published"),
            @ApiResponse(responseCode = "409", description = "The claim is no longer held, or a layer is missing")
    })
    @PostMapping("/{challengeId}/complete")
    public ResponseEntity<Void> complete(@PathVariable String challengeId, @RequestBody CompleteRequest request) {
        boolean done = builds.complete(challengeId, request.claimToken(), request.commitSha(), request.arches());
        return ResponseEntity.status(done ? HttpStatus.NO_CONTENT : HttpStatus.CONFLICT).build();
    }

    /**
     * Uploads a layer blob for a held build.
     * @param challengeId the challenge
     * @param sha256 the expected digest
     * @param claimToken the claim token
     * @param request the upload request
     * @return an empty response on success
     * @throws IOException if reading or storing the blob fails
     */
    @PutMapping("/{challengeId}/blobs/{sha256}")
    public ResponseEntity<Void> putBlob(@PathVariable String challengeId, @PathVariable String sha256,
            @RequestHeader(value = "X-Claim-Token", required = false) String claimToken,
            HttpServletRequest request) throws IOException {
        requireClaim(challengeId, claimToken);
        if (!"application/octet-stream".equalsIgnoreCase(request.getContentType())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        long length = request.getContentLengthLong();
        if (length < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            builds.putBlob(sha256, length, request.getInputStream());
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, null, failure);
        } catch (ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerVolume.UploadTooLargeException failure) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, null, failure);
        } catch (ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerVolume.DigestMismatchException failure) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, null, failure);
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * Uploads a manifest for a held build.
     * @param challengeId the challenge
     * @param alias the toolchain alias
     * @param arch the architecture
     * @param claimToken the claim token
     * @param request the upload request
     * @return an empty response on success
     * @throws IOException if reading or storing the manifest fails
     */
    @PutMapping("/{challengeId}/manifests/{alias}/{arch}")
    public ResponseEntity<Void> putManifest(@PathVariable String challengeId, @PathVariable String alias,
            @PathVariable String arch, @RequestHeader(value = "X-Claim-Token", required = false) String claimToken,
            HttpServletRequest request) throws IOException {
        requireClaim(challengeId, claimToken);
        if (request.getContentLengthLong() < 0 || request.getContentLengthLong() > MAX_MANIFEST_BYTES
                || request.getContentType() == null
                || !request.getContentType().toLowerCase(Locale.getDefault()).startsWith("application/json")) {
            throw new ResponseStatusException(request.getContentLengthLong() > MAX_MANIFEST_BYTES
                    ? HttpStatus.PAYLOAD_TOO_LARGE : HttpStatus.BAD_REQUEST);
        }
        byte[] bytes = request.getInputStream().readNBytes(MAX_MANIFEST_BYTES + 1);
        if (bytes.length > MAX_MANIFEST_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        try {
            builds.putManifest(challengeId, claimToken, alias, arch, bytes);
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, null, failure);
        } catch (ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerVolume.MissingBlobException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, null, failure);
        }
        return ResponseEntity.noContent().build();
    }

    private void requireClaim(String challengeId, String claimToken) {
        if (!builds.hasValidClaim(challengeId, claimToken)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    /**
     * Records a failed build.
     * @param challengeId the challenge
     * @param request the claim and the failure
     * @return 204, or 409 when the claim is no longer held
     */
    @Operation(summary = "Fail a stack layer build")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "The failure is recorded"),
            @ApiResponse(responseCode = "409", description = "The claim is no longer held")
    })
    @PostMapping("/{challengeId}/fail")
    public ResponseEntity<Void> fail(@PathVariable String challengeId, @RequestBody FailRequest request) {
        boolean recorded = builds.fail(challengeId, request.claimToken(), request.error());
        return ResponseEntity.status(recorded ? HttpStatus.NO_CONTENT : HttpStatus.CONFLICT).build();
    }

    /**
     * Reads the build state of a challenge.
     * @param challengeId the challenge
     * @return 200 with the state, or 404 when no build was ever claimed
     */
    @Operation(summary = "Read the stack layer build state of a challenge")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The build state"),
            @ApiResponse(responseCode = "404", description = "No build was ever claimed")
    })
    @GetMapping("/{challengeId}")
    public ResponseEntity<StatusResponse> status(@PathVariable String challengeId) {
        return builds.status(challengeId)
                .map(row -> new StatusResponse(row.getChallengeId(), row.getState().name(), row.getCommitSha(),
                        row.getBuiltCommitSha(), row.getAttempts(), row.getError(), row.getUpdatedAt()))
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}

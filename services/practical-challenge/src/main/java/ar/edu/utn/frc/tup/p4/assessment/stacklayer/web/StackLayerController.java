package ar.edu.utn.frc.tup.p4.assessment.stacklayer.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerBlob;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.application.StackLayerService;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerEntry;
import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerUnavailableException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * REST controller for serving guest VM stack-layer manifests and blobs.
 * Protected by gateway session token authentication with scope {@code assessment.ingest}.
 */
@Tag(name = "Assessment stack layer", description = "Distribution of guest VM stack manifests and layer blobs")
@RestController
@RequestMapping("${app.api.private-path}/assessment/sessions/{sessionId}/stack-layer")
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class StackLayerController {

    /** 64-character lowercase hexadecimal sha256 pattern. */
    private static final Pattern SHA256_PATTERN = Pattern.compile("^[0-9a-f]{64}$");

    /** Service providing manifest and blob streaming. */
    private final StackLayerService stackLayerService;

    /**
     * Gets the signed stack-layer manifest for the requested architecture.
     *
     * @param sessionId the session UUID
     * @param arch target architecture (e.g. aarch64, x86_64)
     * @param principal authenticated session principal
     * @return 200 with raw manifest JSON bytes, or 404 if absent / arch unknown / session mismatch
     */
    @Operation(summary = "Get stack layer manifest",
            description = "Retrieves the raw signed JSON manifest bytes for the given architecture. "
                    + "Requires scope assessment.ingest.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Signed manifest JSON"),
            @ApiResponse(responseCode = "404", description = "Manifest absent, unknown arch, or session mismatch")
    })
    @GetMapping(value = "/manifest", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> getManifest(
            @PathVariable UUID sessionId,
            @RequestParam String arch,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        if (!sessionId.equals(principal.sessionId())) {
            return ResponseEntity.notFound().build();
        }
        Optional<byte[]> manifest = stackLayerService.getManifest(sessionId, principal.attemptId(), arch);
        return manifest.map(bytes -> ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(bytes))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Gets one signed manifest per toolchain of the session stack (C3): Java gets the Maven layer, a
     * JavaScript or TypeScript challenge the Node one.
     *
     * @param sessionId the session UUID
     * @param arch target architecture (e.g. aarch64, x86_64)
     * @param principal authenticated session principal
     * @return 200 with the layers, 404 on session mismatch or unknown arch, or 503 when a toolchain of
     *         the stack has no layer published for the architecture
     */
    @Operation(summary = "List the stack layers of the session",
            description = "Returns one signed manifest per toolchain of the session stack, base64 of the "
                    + "stored bytes. Requires scope assessment.ingest.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The layers of the session"),
            @ApiResponse(responseCode = "404", description = "Feature off, unknown arch, or session mismatch"),
            @ApiResponse(responseCode = "503", description = "A toolchain of the stack has no published layer")
    })
    @GetMapping(value = "/manifests", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<StackLayerManifestsResponse> getManifests(
            @PathVariable UUID sessionId,
            @RequestParam String arch,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) {
        if (!sessionId.equals(principal.sessionId())) {
            return ResponseEntity.notFound().build();
        }
        Optional<List<StackLayerEntry>> layers;
        try {
            layers = stackLayerService.getManifests(sessionId, principal.attemptId(), arch);
        } catch (StackLayerUnavailableException missing) {
            // Not a 404: the desktop reads 404 as an older backend and falls back to a single Maven layer.
            log.warn("Session {} asked for stack layers on {}: {}", sessionId, arch, missing.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
        return layers.map(entries -> ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(new StackLayerManifestsResponse(arch, entries.stream()
                        .map(entry -> new StackLayerManifestsResponse.Layer(entry.family(),
                                Base64.getEncoder().encodeToString(entry.manifest())))
                        .toList())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Gets the stack-layer blob by sha256 with HTTP Range support.
     *
     * @param sessionId the session UUID
     * @param sha256 64-hex sha256 digest of the blob
     * @param rangeHeader optional Range HTTP header
     * @param principal authenticated session principal
     * @return 200 with full blob bytes, 206 with byte range, 416 on unsatisfiable range, 400 on bad sha256, or 404
     */
    @Operation(summary = "Get stack layer blob",
            description = "Streams the stack layer blob bytes with Range support. Requires scope assessment.ingest.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Full blob content"),
            @ApiResponse(responseCode = "206", description = "Partial blob content"),
            @ApiResponse(responseCode = "400", description = "Invalid sha256 format"),
            @ApiResponse(responseCode = "404", description = "Blob not found, not named in manifest, or session mismatch"),
            @ApiResponse(responseCode = "416", description = "Range not satisfiable")
    })
    @GetMapping("/blob/{sha256}")
    public ResponseEntity<?> getBlob(
            @PathVariable UUID sessionId,
            @PathVariable String sha256,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            @RequestAttribute(SessionPrincipal.ATTRIBUTE) SessionPrincipal principal) throws IOException {
        if (!sessionId.equals(principal.sessionId())) {
            return ResponseEntity.notFound().build();
        }
        if (sha256 == null || !SHA256_PATTERN.matcher(sha256).matches()) {
            return ResponseEntity.badRequest().build();
        }
        Optional<StackLayerBlob> blobOptional = stackLayerService.getBlob(sessionId, principal.attemptId(), sha256);
        if (blobOptional.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        StackLayerBlob blob = blobOptional.get();
        long totalLength = blob.contentLength();

        if (rangeHeader != null && !rangeHeader.isBlank()) {
            return serveRange(blob.resource(), totalLength, rangeHeader);
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .contentLength(totalLength)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(blob.resource());
    }

    private ResponseEntity<?> serveRange(Resource resource, long totalLength, String rangeHeader) throws IOException {
        List<HttpRange> ranges;
        try {
            ranges = HttpRange.parseRanges(rangeHeader);
        } catch (IllegalArgumentException ex) {
            return unsatisfiableRange(totalLength);
        }
        if (ranges.isEmpty()) {
            return unsatisfiableRange(totalLength);
        }
        ResourceRegion region;
        try {
            region = ranges.get(0).toResourceRegion(resource);
        } catch (IllegalArgumentException ex) {
            return unsatisfiableRange(totalLength);
        }
        long start = region.getPosition();
        long count = region.getCount();
        long end = start + count - 1;
        if (start >= totalLength || count <= 0) {
            return unsatisfiableRange(totalLength);
        }

        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + totalLength)
                .contentLength(count)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(region);
    }

    private static ResponseEntity<?> unsatisfiableRange(long totalLength) {
        return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + totalLength)
                .build();
    }

}

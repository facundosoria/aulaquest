package ar.edu.utn.frc.tup.p4.assessment.stacklayer.application;

import ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerEntry;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Port/service for resolving stack-layer manifests and blobs.
 */
@SuppressWarnings("PMD.CommentSize")
public interface StackLayerService {

    /**
     * Retrieves the raw manifest bytes for the given session, attempt and architecture.
     *
     * @param sessionId the session UUID
     * @param attemptId the attempt identifier
     * @param arch the target architecture (e.g. aarch64, x86_64)
     * @return Optional containing the signed manifest bytes if present, or empty
     */
    Optional<byte[]> getManifest(UUID sessionId, String attemptId, String arch);

    /**
     * Retrieves one signed manifest per toolchain of the session stack, in the stack's order: a Java
     * challenge gets {@code maven}, a JavaScript one {@code node}. The toolchains come from the stack the
     * session paired with, so the layers always match what the desktop received.
     *
     * @param sessionId the session UUID
     * @param attemptId the attempt identifier
     * @param arch the target architecture (e.g. aarch64, x86_64)
     * @return the layers, or empty when the feature is off, the session does not match or the arch is invalid
     * @throws ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain.StackLayerUnavailableException when a
     *         toolchain of the stack has no published layer for the architecture
     */
    Optional<List<StackLayerEntry>> getManifests(UUID sessionId, String attemptId, String arch);

    /**
     * Retrieves the blob for the given session, attempt and layer sha256.
     *
     * @param sessionId the session UUID
     * @param attemptId the attempt identifier
     * @param sha256 the sha256 digest of the layer blob
     * @return Optional containing the blob resource and length if verified, or empty
     */
    Optional<StackLayerBlob> getBlob(UUID sessionId, String attemptId, String sha256);
}

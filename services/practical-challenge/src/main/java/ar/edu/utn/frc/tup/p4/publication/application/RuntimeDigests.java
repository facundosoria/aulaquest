package ar.edu.utn.frc.tup.p4.publication.application;

import java.util.Optional;

/**
 * Port to the digests of the approved runtimes. A digest exists only when an operator verified it; nothing
 * is ever derived from a floating tag, so a runtime without one stays unverified and blocks the freeze.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface RuntimeDigests {

    /**
     * Finds the verified digest of a runtime.
     * @param runtimeRef the approved runtime a component names
     * @return the {@code sha256:<64 hex>} digest, empty when none is verified
     */
    Optional<String> verifiedDigest(String runtimeRef);

    /**
     * Finds the verified digest of the runtime as one technology runs it. Technologies that share a runtime
     * can run it from different images (TypeScript and Angular run Node from the TypeScript stack section),
     * so the digest frozen for a component must be the one of the image its stack will actually mount.
     * @param runtimeRef the approved runtime a component names
     * @param technologyId the catalog technology of the component, may be null
     * @return the {@code sha256:<64 hex>} digest, empty when none is verified
     */
    default Optional<String> verifiedDigest(String runtimeRef, String technologyId) {
        return verifiedDigest(runtimeRef);
    }
}

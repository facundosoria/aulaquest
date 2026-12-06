package ar.edu.utn.frc.tup.p4.assessment.stacklayer.web;

import java.util.List;

/**
 * The stack layers of a session for one architecture (C3): one entry per toolchain of the session
 * stack, in the stack's order.
 *
 * @param arch the architecture the layers were built for
 * @param layers one layer per toolchain
 */
@SuppressWarnings("PMD.CommentSize")
public record StackLayerManifestsResponse(String arch, List<Layer> layers) {

    /**
     * One layer of the session.
     *
     * @param family toolchain alias the guest mounts the layer as, for example {@code maven} or {@code node}
     * @param manifest the stored signed manifest, base64 of its exact bytes so the signature still verifies
     */
    public record Layer(String family, String manifest) {
    }
}

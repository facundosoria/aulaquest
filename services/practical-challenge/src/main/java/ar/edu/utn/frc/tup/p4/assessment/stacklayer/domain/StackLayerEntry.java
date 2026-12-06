package ar.edu.utn.frc.tup.p4.assessment.stacklayer.domain;

/**
 * One stack layer a session needs: the toolchain alias it serves (the family the guest mounts it as)
 * and the raw signed manifest bytes, exactly as stored.
 *
 * @param family toolchain alias of the session stack, for example {@code maven} or {@code node}
 * @param manifest raw signed manifest JSON
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ArrayIsStoredDirectly", "PMD.MethodReturnsInternalArray"})
public record StackLayerEntry(String family, byte[] manifest) {
}

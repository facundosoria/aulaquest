package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.util.Objects;

/**
 * Hash links of one stored client event together with its seq, used to check a gap against all the
 * events already stored inside it.
 *
 * @param seq client seq of the event
 * @param prevHash hash of the event before it
 * @param hash its own event hash
 */
@SuppressWarnings("PMD.CommentSize")
public record StoredLink(long seq, String prevHash, String hash) {

    /** Validates the required fields. */
    public StoredLink {
        Objects.requireNonNull(prevHash, "prevHash is required");
        Objects.requireNonNull(hash, "hash is required");
    }
}

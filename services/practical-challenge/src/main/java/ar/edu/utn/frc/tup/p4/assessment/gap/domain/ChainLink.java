package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.util.Objects;

/**
 * Hash links of one stored client event, used to check that late data
 * fits between its neighbours.
 *
 * @param prevHash hash of the event before it
 * @param hash its own event hash
 */
public record ChainLink(String prevHash, String hash) {

    /** Validates the required fields. */
    public ChainLink {
        Objects.requireNonNull(prevHash, "prevHash is required");
        Objects.requireNonNull(hash, "hash is required");
    }
}

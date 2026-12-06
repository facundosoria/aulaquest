package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import java.util.List;

/**
 * The fingerprints of one submission, with the files they point to.
 *
 * @param files paths of the files that carry fingerprints, indexed by {@link Fingerprint#file()}
 * @param prints the selected k-grams, the starter's already removed
 * @param effectiveTokens k-grams that remained after removing the starter, the size the minimum is measured on
 */
@SuppressWarnings("PMD.CommentSize")
public record FingerprintSet(List<String> files, List<Fingerprint> prints, int effectiveTokens) {

    /** Copies the lists, so the set stays immutable. */
    public FingerprintSet {
        files = List.copyOf(files);
        prints = List.copyOf(prints);
    }
}

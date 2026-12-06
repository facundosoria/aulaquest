package ar.edu.utn.frc.tup.p4.challenges.model;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * What the practical peer answered. Anything that is not a complete {@link Outcome#FROZEN}
 * answer is never turned into a confirmation.
 * @param outcome peer decision, or UNAVAILABLE when no usable answer exists
 * @param publicationId publication identity Tema 05 expects back on attempt creation; a canonical UUID
 * @param revision opaque Practical revision
 * @param identity refs, ledger version and hashes the peer froze
 * @param diagnostics human-readable reasons, empty when none
 */
@SuppressWarnings("PMD.CommentSize")
public record FreezeAnswer(Outcome outcome, String publicationId, String revision, PracticalIdentity identity,
        List<String> diagnostics) {

    /** Peer decision. */
    public enum Outcome {
        /** The peer froze the content. */
        FROZEN,
        /** The peer refused to freeze the content. */
        REJECTED,
        /** The peer stored nothing because the draft is a v1 challenge without composition. */
        LEGACY,
        /** No answer, or an answer that cannot be trusted. */
        UNAVAILABLE
    }

    /** Builds the answer for a peer that could not be reached or answered incompletely.
     * @param reason diagnostic to report
     * @return an UNAVAILABLE answer
     */
    public static FreezeAnswer unavailable(String reason) {
        return new FreezeAnswer(Outcome.UNAVAILABLE, null, null, null, List.of(reason));
    }

    /** Tells whether the answer carries everything a CONFIRMED journal row requires.
     * The publication identity must be the canonical UUID Tema 05 validates on {@code publication_id}
     * when an attempt is created, so the value Motor stores is exactly the one it can echo back.
     * @return true only for a FROZEN answer with a UUID publication, a revision and a complete identity
     */
    public boolean confirmable() {
        return outcome == Outcome.FROZEN && isCanonicalUuid(publicationId)
                && revision != null && !revision.isBlank() && identity != null && identity.complete();
    }

    private static boolean isCanonicalUuid(String value) {
        if (value == null) {
            return false;
        }
        try {
            return UUID.fromString(value).toString().equals(value.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException notUuid) {
            return false;
        }
    }
}

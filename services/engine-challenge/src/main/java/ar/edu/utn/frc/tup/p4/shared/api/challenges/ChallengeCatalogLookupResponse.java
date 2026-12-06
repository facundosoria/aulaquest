package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import java.util.List;
import java.util.UUID;

/**
 * Published challenges found by a catalog lookup, in no guaranteed order.
 *
 * @param items one entry per requested identifier that is published; others are omitted
 */
// PMD.CommentSize conflicts with the per-component javadoc Checkstyle requires.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeCatalogLookupResponse(List<Item> items) {

    /**
     * One published challenge.
     *
     * @param id stable challenge identifier
     * @param status lifecycle status, always PUBLISHED
     * @param title title of the version currently in force, null when it has none
     */
    @SuppressWarnings("PMD.CommentSize")
    public record Item(UUID id, ChallengeStatus status, String title) {
    }
}

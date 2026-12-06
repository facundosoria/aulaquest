package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import java.util.List;

/**
 * Body of the batched catalog lookup used by other services.
 *
 * @param ids challenge identifiers as UUID text; 1 to 100 values, duplicates allowed
 */
// PMD.CommentSize conflicts with the per-component javadoc Checkstyle requires.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeCatalogLookupRequest(List<String> ids) {
}

package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;

import java.util.UUID;

/**
 * Restrictions of the paged challenge list. A {@code null} member, a blank search
 * and {@code false} flags restrict nothing.
 *
 * @param organizationId owning organization; null only for the service catalog
 * @param authorId author identifier; null means all authors
 * @param status status of the identity
 * @param type challenge type
 * @param difficulty difficulty of the current version
 * @param includeArchived whether archived identities are included
 * @param search text matched, ignoring case, against the current title and description
 * @param mandatoryOnly whether only mandatory challenges are listed
 * @param hasContent true for challenges with confirmed content, false for those without
 * @param courseCohortId course cohort whose challenges are listed; null for every cohort
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeListFilter(UUID organizationId, UUID authorId, ChallengeStatus status, ChallengeType type,
        ChallengeDifficulty difficulty, boolean includeArchived, String search, boolean mandatoryOnly,
        Boolean hasContent, String courseCohortId) {

    /** Normalizes the search text. */
    public ChallengeListFilter {
        search = normalized(search);
    }

    private static String normalized(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return text.trim();
    }
}

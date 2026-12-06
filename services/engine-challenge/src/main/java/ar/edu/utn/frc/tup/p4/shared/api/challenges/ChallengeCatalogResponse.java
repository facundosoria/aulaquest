package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Catalog view of a challenge, for other services that need to check whether it
 * exists and whether it can still be used.
 *
 * <p>It deliberately carries identity, lifecycle and ownership only: title,
 * instructions and material reference stay out, because a consumer placing a
 * challenge on a roadmap node has no business reading its academic content.
 * The author travels here because that consumer has to decide whether the
 * caller may place the challenge, and the published list is not enough: a
 * draft is never in it.
 *
 * @param id stable challenge identifier
 * @param authorId author of the challenge, the value the list already exposes
 * @param status challenge lifecycle status
 * @param currentVersion number of the version currently in force, null while
 *     the challenge has no version yet
 * @param type challenge content type
 */
// PMD.CommentSize conflicts with the per-component javadoc Checkstyle requires.
@SuppressWarnings("PMD.CommentSize")
public record ChallengeCatalogResponse(
        UUID id,
        @JsonProperty("author_id")
        UUID authorId,
        ChallengeStatus status,
        @JsonProperty("current_version")
        Integer currentVersion,
        ChallengeType type) {
}

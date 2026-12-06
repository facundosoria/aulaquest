package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;

import java.util.List;
import java.util.UUID;

/**
 * Check of an answer key that needs more than reading it, for example running
 * the reference solution. The completeness rule of the template (which only
 * reads files) calls it once the key is well formed.
 */
public interface InlineKeyReadiness {

    /**
     * Tells whether this check applies to a challenge type.
     * @param type the challenge type
     * @return true when the check has something to say about keys of that type
     */
    boolean appliesTo(ChallengeType type);

    /**
     * Runs the check.
     * @param key a well formed answer key of a type this check applies to
     * @return the problems found, empty when the key is ready
     */
    List<String> problems(AnswerKey key);

    /**
     * Runs the check with the organization that owns the persisted challenge.
     * @param key a well formed answer key of a type this check applies to
     * @param organizationId organization owning the challenge
     * @return the problems found, empty when the key is ready
     */
    default List<String> problems(AnswerKey key, UUID organizationId) {
        return problems(key);
    }
}

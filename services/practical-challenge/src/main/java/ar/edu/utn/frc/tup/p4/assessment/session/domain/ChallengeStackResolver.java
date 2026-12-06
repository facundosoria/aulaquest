package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.StackProperties;

import java.util.Optional;

/**
 * Resolves the stack declared by one practical challenge.
 *
 * <p>The resolver returns an empty value when the challenge has no dedicated stack;
 * callers then use the configured compatibility stack.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeStackResolver {

    /**
     * Finds the stack for a challenge identifier.
     * @param challengeId challenge identifier
     * @return the challenge stack when one is declared
     */
    Optional<StackProperties> resolve(String challengeId);
}

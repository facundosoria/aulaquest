package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;

import java.util.List;

import java.util.Map;

/**
 * Gives the environment the challenge of an attempt runs in (CON-400, CON-403). The
 * real source is T02; until then a mock adapter answers with a fixed stack.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeEnvironmentPort {

    /**
     * Gives the stack the desktop app builds and runs the attempt with. It is
     * delivered unchanged, and only the app interprets it.
     * @param attempt the attempt
     * @return the stack, in the CON-400 shape, with images pinned by digest
     */
    Map<String, Object> stackOf(AttemptEntity attempt);

    /**
     * Gives the digest-pinned toolchains of a challenge's session stack for the layer queue.
     * @param challenge the challenge whose stack is requested
     * @return selected aliases and images; empty when no guest toolchains are needed
     */
    default List<Toolchain> toolchainsOf(PracticalChallengeEntity challenge) {
        AttemptEntity attempt = AttemptEntity.builder().practicalChallenge(challenge).build();
        Object entries = stackOf(attempt).get("toolchains");
        if (!(entries instanceof List<?> toolchains)) {
            return List.of();
        }
        return toolchains.stream().filter(Map.class::isInstance).map(Map.class::cast)
                .map(entry -> new Toolchain(String.valueOf(entry.get("alias")),
                        String.valueOf(entry.get("image")))).toList();
    }

    /**
     * Gives the AI policy of the challenge (CON-403).
     * @param attempt the attempt
     * @return the policy, {@code SOCRATIC_TUTOR} when LLM is allowed, or {@code NONE} when disabled
     */
    String aiPolicyOf(AttemptEntity attempt);
}

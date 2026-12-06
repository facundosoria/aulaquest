package com.utn.socialnotifications.shared.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Payload of {@code CHALLENGE_COMPLETED} on {@code challenges.events}, Motor wire v8.
 *
 * <p>The student is {@code id_user}. Score and attempt number live under {@code result}.
 * {@code student_id} and camelCase names are not accepted.</p>
 *
 * @param idUser student who completed the challenge.
 * @param challengeId challenge identifier.
 * @param result outcome of the attempt, when the event carries one.
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChallengeCompletedPayload(
        String idUser,
        String challengeId,
        Result result
) {

    /**
     * Builds a payload whose result only carries the score and the attempt number.
     *
     * @param idUser student identifier.
     * @param challengeId challenge identifier.
     * @param score score achieved.
     * @param attemptNumber attempt sequence number.
     */
    public ChallengeCompletedPayload(final String idUser, final String challengeId,
                                     final Integer score, final Integer attemptNumber) {
        this(idUser, challengeId, new Result(score, attemptNumber));
    }

    /**
     * Builds a payload that only identifies the student and the challenge.
     *
     * @param idUser student identifier.
     * @param challengeId challenge identifier.
     */
    public ChallengeCompletedPayload(final String idUser, final String challengeId) {
        this(idUser, challengeId, null);
    }

    /**
     * Outcome block of a completed challenge.
     *
     * @param score score achieved.
     * @param attemptNumber attempt sequence number.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Result(Integer score, Integer attemptNumber) {
    }
}

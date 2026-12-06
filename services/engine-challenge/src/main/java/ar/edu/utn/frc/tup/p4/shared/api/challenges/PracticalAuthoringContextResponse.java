package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Motor-owned metadata for practical authoring.
 *
 * @param challengeId challenge identifier owned by Motor
 * @param authorId professor who owns the challenge
 * @param type challenge type
 * @param status current challenge status
 * @param title title of the current version
 * @param difficulty difficulty of the current version
 * @param currentVersion current academic version number
 * @param courseCohortId course cohort that owns the challenge, or null when only its author owns it
 * @param ideTutorial true only when the challenge is the IDE tutorial (never grants rewards); omitted otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record PracticalAuthoringContextResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("author_id")
        UUID authorId,

        @JsonProperty("type")
        String type,

        @JsonProperty("status")
        String status,

        @JsonProperty("title")
        String title,

        @JsonProperty("difficulty")
        String difficulty,

        @JsonProperty("current_version")
        Integer currentVersion,

        @JsonProperty("course_cohort_id")
        String courseCohortId,

        @JsonProperty("ide_tutorial") @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean ideTutorial) {
}

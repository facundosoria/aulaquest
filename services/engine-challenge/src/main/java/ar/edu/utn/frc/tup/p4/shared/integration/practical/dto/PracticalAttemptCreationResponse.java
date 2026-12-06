package ar.edu.utn.frc.tup.p4.shared.integration.practical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/** Response returned by Tema 05 after creating the workspace and attempt.
 * @param attemptId identifier assigned by Motor and returned by Tema 05
 * @param practicalChallengeId challenge whose workspace was created
 * @param challengeTitle title stored by Tema 05
 * @param creationDatetime timestamp of the remote attempt creation
 * @param status remote attempt status
 * @param requestedCourseId course ID echoed by Tema 05
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record PracticalAttemptCreationResponse(
        @JsonProperty("id")
        UUID attemptId,

        @JsonProperty("practical_challenge_id")
        UUID practicalChallengeId,

        @JsonProperty("challenge_title")
        String challengeTitle,

        @JsonProperty("creation_datetime")
        Instant creationDatetime,

        @JsonProperty("status")
        String status,

        @JsonProperty("requested_course_id")
        UUID requestedCourseId) {
}

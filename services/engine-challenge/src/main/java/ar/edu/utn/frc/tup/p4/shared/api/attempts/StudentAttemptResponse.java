package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/** One own attempt with its historical challenge context.
 * @param challengeId challenge identity
 * @param courseId course or cohort identity
 * @param title title of the version used for the attempt
 * @param type theoretical or practical challenge
 * @param detail history item with visibility and penalty rules applied
 */
public record StudentAttemptResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,
        @JsonProperty("course_id")
        UUID courseId,
        String title,
        ChallengeType type,
        AttemptDetailResponse detail
) {
}

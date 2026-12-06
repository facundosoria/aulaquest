package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * Lightweight view of a challenge for the teaching screens that only need to name it and show its
 * attempt rules, such as the roadmap node editor (#52 of the pending tasks).
 *
 * <p>It is read from the current version alone: no content service is called and no ownership is
 * checked, so a professor editing a node that uses a colleague's challenge can still name it. The
 * caller's organization is checked: another organization's challenge is not found.
 *
 * @param challengeId challenge identifier
 * @param title title of the current version
 * @param type content type
 * @param status lifecycle status; an archived challenge still answers, so the caller can say so
 * @param difficulty difficulty of the current version
 * @param currentVersion number of the version in force
 * @param retries retries the current version allows
 * @param timeLimitMinutes time limit of the current version, null when unlimited
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Lightweight view of a challenge: name, lifecycle and attempt rules of its current version")
public record ChallengeSummaryResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        String title,

        ChallengeType type,

        ChallengeStatus status,

        ChallengeDifficulty difficulty,

        @JsonProperty("current_version")
        Integer currentVersion,

        Integer retries,

        @JsonProperty("time_limit_minutes")
        Integer timeLimitMinutes) {
}

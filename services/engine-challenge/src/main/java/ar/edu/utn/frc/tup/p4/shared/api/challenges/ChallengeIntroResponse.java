package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * What a student reads about a published challenge before opening an attempt: the author's HTML
 * statement and the rules that decide how the attempt goes. It never exposes the material
 * reference, the correction keys nor the author.
 *
 * @param challengeId challenge identity
 * @param title current title
 * @param description author's raw HTML statement; the engine stores it as written, so the client
 *     must sanitize it before rendering
 * @param type THEORETICAL or PRACTICAL
 * @param difficulty current difficulty
 * @param retries attempts the student may open, null when unlimited
 * @param timeLimitMinutes minutes an attempt lasts, null without a limit
 * @param dueDate deadline, null without one
 * @param approvalThreshold score needed to pass
 * @param thresholdInclusive always true; retained for older clients
 * @param xp experience the challenge rewards, null when it gives none
 * @param coins coins the challenge rewards, null when it gives none
 * @param itemsAllowed whether the student may use items in the attempt
 * @param llmAllowed whether the student may use the AI assistant in the attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeIntroResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,
        String title,
        String description,
        String type,
        String difficulty,
        Integer retries,
        @JsonProperty("time_limit_minutes")
        Integer timeLimitMinutes,
        @JsonProperty("due_date")
        LocalDateTime dueDate,
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,
        @JsonProperty("threshold_inclusive")
        Boolean thresholdInclusive,
        Integer xp,
        Integer coins,
        @JsonProperty("items_allowed")
        Boolean itemsAllowed,
        @JsonProperty("llm_allowed")
        Boolean llmAllowed) {
}

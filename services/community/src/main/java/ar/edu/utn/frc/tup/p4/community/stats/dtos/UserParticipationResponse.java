package ar.edu.utn.frc.tup.p4.community.stats.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Participation of one user in one cohort community, over visible content only.
 * A user with no activity gets real zeros.
 *
 * @param cohortId cohort measured
 * @param userId user measured
 * @param status always OK: zero activity is a real answer, not missing data
 * @param generatedAt instant the figures were computed, UTC
 * @param questionsCount visible questions authored by the user
 * @param answersCount visible answers authored by the user
 * @param answersAccepted authored answers marked as accepted
 * @param answersTeacherValidated authored answers with the teacher seal
 */
// One @param per record component exceeds the PMD comment size limit.
@SuppressWarnings("PMD.CommentSize")
public record UserParticipationResponse(
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("user_id") UUID userId,
        @JsonProperty("status") String status,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("questions_count") long questionsCount,
        @JsonProperty("answers_count") long answersCount,
        @JsonProperty("answers_accepted") long answersAccepted,
        @JsonProperty("answers_teacher_validated") long answersTeacherValidated
) {
}

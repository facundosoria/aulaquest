package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Full read-only view of a challenge for teaching and management roles (#302).
 *
 * <p>It bypasses enrolment and ownership on purpose: a professor or a gestor verifies
 * a challenge from the roadmap without enrolling as a student, and nothing here opens
 * an attempt or reserves anything.
 *
 * @param challengeId challenge identifier
 * @param title title of the current version
 * @param description statement of the current version
 * @param type THEORETICAL or PRACTICAL
 * @param difficulty difficulty of the current version
 * @param status lifecycle status of the challenge
 * @param currentVersion number of the current version
 * @param contentReference reference to the associated material, or null
 * @param dueDate delivery deadline of the current version, or null
 * @param approvalThreshold approval threshold of the current version
 * @param mandatory whether the challenge is mandatory by default
 * @param retries retries allowed by the version, before any node override
 * @param settings full configuration of the current version (G09-HU37)
 * @param theoreticalContent Tema 04 content of the challenge, or null when there is
 *     none or the challenge is practical
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengePreviewResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,
        String title,
        String description,
        String type,
        String difficulty,
        String status,
        @JsonProperty("current_version")
        Integer currentVersion,
        @JsonProperty("content_reference")
        String contentReference,
        @JsonProperty("due_date")
        LocalDateTime dueDate,
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,
        Boolean mandatory,
        Integer retries,
        ChallengeSettingsBody settings,
        @JsonProperty("theoretical_content")
        TheoreticalContent theoreticalContent) {

    /**
     * Tema 04's content of a theoretical challenge, without correction keys.
     *
     * @param contentId Tema 04 content identity
     * @param totalPoints sum of the question points
     * @param correction immediate or deferred correction
     * @param gradeScale grade scale of the content
     * @param quizMode standard or wizard quiz
     * @param presentationMode classic or arcade presentation
     * @param navigation free or forward-only navigation
     * @param levelKind walkway or tower level layout
     * @param questions questions in display order, as a student would see them
     */
    public record TheoreticalContent(
            @JsonProperty("content_id")
            UUID contentId,
            @JsonProperty("total_points")
            BigDecimal totalPoints,
            String correction,
            @JsonProperty("grade_scale")
            Integer gradeScale,
            @JsonProperty("quiz_mode")
            String quizMode,
            @JsonProperty("presentation_mode")
            String presentationMode,
            String navigation,
            @JsonProperty("level_kind")
            String levelKind,
            List<Question> questions) {

        /**
         * One previewed question.
         *
         * @param order display position
         * @param points question points
         * @param type question type
         * @param statement question statement
         * @param payload visible question data, never the correction criterion
         */
        public record Question(
                Integer order,
                BigDecimal points,
                String type,
                String statement,
                JsonNode payload) {
        }
    }
}

package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Tema 04's description of a challenge's current content, without correction keys (G09-HU46).
 *
 * @param challengeId challenge whose content was described
 * @param contentId Tema 04 content identity
 * @param sourceRevision revision the Motor freezes on publication and requires on copy
 * @param totalPoints sum of the question points
 * @param correction immediate or deferred correction
 * @param gradeScale grade scale of the content
 * @param quizMode standard or wizard quiz
 * @param presentationMode classic or arcade presentation
 * @param navigation free or forward-only navigation
 * @param levelKind walkway or tower level layout
 * @param questions questions in display order, as a student would see them
 */
@SuppressWarnings("PMD.CommentSize")
@JsonIgnoreProperties(ignoreUnknown = true)
public record TheoreticalContentDescriptorResponse(
        @JsonProperty("challenge_id")
        UUID challengeId,

        @JsonProperty("content_id")
        UUID contentId,

        @JsonProperty("source_revision")
        String sourceRevision,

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
     * One question of the described content.
     *
     * @param order display position
     * @param points question points
     * @param type question type
     * @param statement question statement
     * @param payload visible question data, never the correction criterion
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Question(
            Integer order,
            BigDecimal points,
            String type,
            String statement,
            JsonNode payload) {
    }
}

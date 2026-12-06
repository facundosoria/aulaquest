package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAnySetter;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Text-only patch; omitted collections preserve the existing automatic or teacher content.
 *
 * @param summary replacement general guidance, null to keep the current one
 * @param criterionFeedback replacement explanations by criterion
 * @param commentBodies replacement bodies by comment identity
 * @param removedComments comment identities to drop from the publication
 */
@SuppressWarnings("PMD.CommentSize")
public record EditGradingFeedbackRequest(@JsonProperty("summary") String summary,
                                        @JsonProperty("criterion_feedback") Map<String, String> criterionFeedback,
                                        @JsonProperty("comment_bodies") Map<UUID, String> commentBodies,
                                        @JsonProperty("removed_comments") Set<UUID> removedComments) {
    /** Never silently accepts score, weight or unsupported edit options under a permissive HTTP mapper. */
    @JsonAnySetter
    public void rejectUnknown(String key, Object value) {
        throw new IllegalArgumentException("Unsupported grading feedback edit field");
    }
}

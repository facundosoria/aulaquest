package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * Student-visible academic feedback, separate from private inference payload retention and numeric grading.
 * @param summary published general guidance
 * @param criteria explanations in original rubric order
 * @param comments contextual guidance with stable identities across teacher edits
 * @param language normalized feedback language ({@code es|en|pt}), null for legacy content
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingFeedbackContent(String summary, List<CriterionFeedback> criteria, List<Comment> comments,
        @JsonInclude(JsonInclude.Include.NON_NULL) String language) {

    /** Bounded comment collection accepted from the model. */
    private static final int MAX_COMMENTS = 100;
    /** Bounded length of one student-visible text. */
    private static final int MAX_TEXT_LENGTH = 5000;

    /**
     * Compatibility constructor without an explicit language (legacy/v1-v4).
     * @param summaryText published general guidance
     * @param criterionList explanations in original rubric order
     * @param commentList contextual guidance
     */
    public GradingFeedbackContent(String summaryText, List<CriterionFeedback> criterionList,
            List<Comment> commentList) {
        this(summaryText, criterionList, commentList, null);
    }

    /** Validates bounded, complete feedback; this is not a semantic-safety approval. */
    public GradingFeedbackContent {
        requireText(summary);
        if (criteria == null || criteria.isEmpty() || comments == null || comments.size() > MAX_COMMENTS) {
            throw new IllegalArgumentException("Feedback must contain criteria and a bounded comment collection");
        }
        criteria = List.copyOf(criteria);
        comments = List.copyOf(comments);
        if (criteria.stream().map(CriterionFeedback::criterionId).distinct().count() != criteria.size()
                || comments.stream().map(Comment::commentId).distinct().count() != comments.size()) {
            throw new IllegalArgumentException("Feedback identifiers must be unique");
        }
    }

    /**
     * Criterion explanation without editable score or weight fields.
     * @param criterionId supplied criterion identity
     * @param feedback explanatory guidance
     * @param scoringGuidance full-score guidance (v5+), null for legacy/v4
     * @param strengths short strengths the student sees (v6), null when there are none
     * @param improvements short improvements the student sees (v6), null when there are none
     */
    public record CriterionFeedback(String criterionId, String feedback,
            @JsonInclude(JsonInclude.Include.NON_NULL) String scoringGuidance,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<String> strengths,
            @JsonInclude(JsonInclude.Include.NON_NULL) List<String> improvements) {
        /**
         * Compatibility constructor without strengths and improvements (v1-v5).
         * @param id supplied criterion identity
         * @param explanation explanatory guidance
         * @param guidance full-score guidance, or null
         */
        public CriterionFeedback(String id, String explanation, String guidance) {
            this(id, explanation, guidance, null, null);
        }

        /**
         * Compatibility constructor without scoring guidance (legacy/v4).
         * @param id supplied criterion identity
         * @param explanation explanatory guidance
         */
        public CriterionFeedback(String id, String explanation) {
            this(id, explanation, null);
        }

        /** Requires a criterion and explanation, and validates the optional guidance and lists. */
        public CriterionFeedback {
            requireText(criterionId);
            requireText(feedback);
            if (scoringGuidance != null) {
                requireText(scoringGuidance);
            }
            strengths = textsOrNull(strengths);
            improvements = textsOrNull(improvements);
        }

        @Override
        public String toString() {
            return "CriterionFeedback[]";
        }
    }

    /**
     * Published comment; teachers change its body without losing its identity or source anchor.
     * @param commentId stable comment identity
     * @param content contextual observation
     */
    public record Comment(UUID commentId, GradingCodeComment content) {
        /** Requires a stable comment identity and bounded text. */
        public Comment {
            if (commentId == null || content == null) {
                throw new IllegalArgumentException("A feedback comment identity and content are required");
            }
            requireText(content.body());
        }

        @Override
        public String toString() {
            return "FeedbackComment[commentId=" + commentId + "]";
        }
    }

    /** Empty lists are stored as absent so v1-v5 content keeps its exact stored shape. */
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private static List<String> textsOrNull(List<String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        values.forEach(GradingFeedbackContent::requireText);
        return List.copyOf(values);
    }

    private static void requireText(String value) {
        if (value == null || value.isBlank() || value.length() > MAX_TEXT_LENGTH || !StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException("Feedback text must contain between 1 and 5000 valid characters");
        }
    }

    @Override
    public String toString() {
        return "GradingFeedbackContent[criterionCount=" + criteria.size() + ", commentCount=" + comments.size() + "]";
    }
}

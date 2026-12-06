package ar.edu.utn.frc.tup.p4.assessment.review.web.dto;

import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.services.LlmGradingFeedbackService;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Explicit student-safe projection; never serializes inference input, private rubric
 * instructions or draft ownership.
 *
 * @param feedbackId stable automatic feedback identity
 * @param grade effective published grade, already reflecting manual precedence
 * @param origin authorship marker of the publication
 * @param teacherModified whether a teacher published any amendment
 * @param revision publication revision
 * @param publishedAt latest publication instant
 * @param content published guidance
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingFeedbackResponse(@JsonProperty("feedback_id") UUID feedbackId,
                                      @JsonProperty("grade") BigDecimal grade,
                                      @JsonProperty("origin") String origin,
                                      @JsonProperty("teacher_modified") boolean teacherModified,
                                      @JsonProperty("revision") int revision,
                                      @JsonProperty("published_at") Instant publishedAt,
                                      @JsonProperty("content") Content content) {

    /**
     * Maps only the effective published academic feedback.
     * @param value internal publication
     * @return student-safe projection
     */
    public static GradingFeedbackResponse from(LlmGradingFeedbackService.Published value) {
        return new GradingFeedbackResponse(value.feedbackId(), value.grade(), "AUTOMATIC", value.teacherModified(),
                value.revision(), value.publishedAt(), Content.from(value.content()));
    }

    /**
     * Explicit public summary and contextual observations.
     *
     * @param summary general guidance
     * @param criteria criterion explanations in rubric order
     * @param comments contextual observations
     * @param language normalized feedback language ({@code es|en|pt}), null for legacy
     */
    public record Content(@JsonProperty("summary") String summary,
                          @JsonProperty("criteria") List<Criterion> criteria,
                          @JsonProperty("comments") List<Comment> comments,
                          @JsonProperty("language") String language) {

        /**
         * Compatibility constructor without language.
         * @param summaryText general guidance
         * @param criterionList criterion explanations in rubric order
         * @param commentList contextual observations
         */
        public Content(String summaryText, List<Criterion> criterionList, List<Comment> commentList) {
            this(summaryText, criterionList, commentList, null);
        }

        /**
         * Maps content without serializing internal Java records.
         * @param value published academic content
         * @return public content projection
         */
        public static Content from(GradingFeedbackContent value) {
            return new Content(value.summary(), value.criteria().stream()
                    .map(criterion -> new Criterion(criterion.criterionId(), criterion.feedback(),
                            criterion.scoringGuidance(), criterion.strengths(), criterion.improvements())).toList(),
                    value.comments().stream().map(comment -> new Comment(comment.commentId(), comment.content().criterionId(),
                            comment.content().path(), comment.content().startLine(), comment.content().endLine(),
                            comment.content().body())).toList(),
                    value.language());
        }
    }

    /**
     * Criterion explanation, without private guidance.
     *
     * @param criterionId supplied criterion identity
     * @param feedback explanatory guidance
     * @param scoringGuidance full-score guidance (v5+), null for legacy/v4
     * @param strengths short strengths (v6), absent for earlier templates
     * @param improvements short improvements (v6), absent for earlier templates
     */
    public record Criterion(@JsonProperty("criterion_id") String criterionId,
                            @JsonProperty("feedback") String feedback,
                            @JsonProperty("scoring_guidance") String scoringGuidance,
                            @JsonProperty("strengths") @JsonInclude(JsonInclude.Include.NON_NULL)
                            List<String> strengths,
                            @JsonProperty("improvements") @JsonInclude(JsonInclude.Include.NON_NULL)
                            List<String> improvements) {
        /**
         * Compatibility constructor without strengths and improvements.
         * @param id supplied criterion identity
         * @param explanation explanatory guidance
         * @param guidance full-score guidance, or null
         */
        public Criterion(String id, String explanation, String guidance) {
            this(id, explanation, guidance, null, null);
        }

        /**
         * Compatibility constructor without scoring guidance.
         * @param id supplied criterion identity
         * @param explanation explanatory guidance
         */
        public Criterion(String id, String explanation) {
            this(id, explanation, null);
        }
    }

    /**
     * No replacement suggestion is generated by the automatic evaluator.
     *
     * @param commentId stable comment identity
     * @param criterionId supplied criterion identity
     * @param path submitted file path
     * @param startLine first line of the inclusive range
     * @param endLine last line of the inclusive range
     * @param body explanatory guidance
     */
    public record Comment(@JsonProperty("comment_id") UUID commentId, @JsonProperty("criterion_id") String criterionId,
                          @JsonProperty("path") String path, @JsonProperty("start_line") int startLine,
                          @JsonProperty("end_line") int endLine, @JsonProperty("body") String body) {
    }

    /**
     * Private working copy, mapped only for the authenticated assigned professor.
     *
     * @param feedbackId stable feedback identity
     * @param baseRevision published revision the draft was copied from
     * @param content working content
     */
    public record Draft(@JsonProperty("feedback_id") UUID feedbackId, @JsonProperty("base_revision") int baseRevision,
                        @JsonProperty("content") Content content) {

        /**
         * Maps one caller's own private working copy.
         * @param value internal draft
         * @return private projection
         */
        public static Draft from(LlmGradingFeedbackService.Draft value) {
            return new Draft(value.feedbackId(), value.baseRevision(), Content.from(value.content()));
        }
    }

    /**
     * Same view as PR236, with an independent private editor for the stable automatic feedback.
     *
     * @param published effective publication, absent when none exists
     * @param draft caller's private working copy, absent when none exists
     * @param aiNotes private notes the evaluator left for the teacher; only the teacher's read fills it, never the
     *        student's, and it is not part of the published content
     */
    public record View(@JsonProperty("published") GradingFeedbackResponse published,
                       @JsonProperty("draft") Draft draft,
                       @JsonProperty("ai_notes") @JsonInclude(JsonInclude.Include.NON_NULL) String aiNotes) {

        /**
         * View without the private evaluator notes, as the student-facing read builds it.
         * @param effective effective publication, absent when none exists
         * @param workingCopy caller's private working copy, absent when none exists
         */
        public View(GradingFeedbackResponse effective, Draft workingCopy) {
            this(effective, workingCopy, null);
        }
    }

    /**
     * Bounded correction-summary projection; source comments and criterion collections stay
     * in the detail read.
     *
     * @param feedbackId stable feedback identity
     * @param grade effective published grade
     * @param origin authorship marker
     * @param teacherModified whether a teacher published any amendment
     * @param revision publication revision
     * @param publishedAt latest publication instant
     * @param summary general guidance
     * @param criterionCount number of published criterion explanations
     * @param commentCount number of published contextual observations
     */
    public record Summary(@JsonProperty("feedback_id") UUID feedbackId,
                          @JsonProperty("grade") BigDecimal grade,
                          @JsonProperty("origin") String origin,
                          @JsonProperty("teacher_modified") boolean teacherModified,
                          @JsonProperty("revision") int revision,
                          @JsonProperty("published_at") Instant publishedAt,
                          @JsonProperty("summary") String summary,
                          @JsonProperty("criterion_count") int criterionCount,
                          @JsonProperty("comment_count") int commentCount) {

        /**
         * Maps published content only; there are no private draft or inference fields.
         * @param value published projection
         * @return bounded summary projection
         */
        public static Summary from(GradingFeedbackResponse value) {
            return new Summary(value.feedbackId(), value.grade(), value.origin(), value.teacherModified(),
                    value.revision(), value.publishedAt(), value.content().summary(),
                    value.content().criteria().size(), value.content().comments().size());
        }
    }
}

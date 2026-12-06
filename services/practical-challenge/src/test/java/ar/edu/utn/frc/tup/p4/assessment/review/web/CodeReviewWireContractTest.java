package ar.edu.utn.frc.tup.p4.assessment.review.web;

import ar.edu.utn.frc.tup.p4.assessment.review.application.AttemptCodeReviewService.ReviewThread;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReview;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeReviewSummary;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeCommentResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeReviewSummaryResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CreateCodeCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CreateCodeReviewSummaryRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.EditCodeCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.EditPublishedCodeCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyCodeCommentResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyCodeReviewResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyCodeReviewSummaryResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.MyCodeReviewsResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.PublishCodeReviewRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeReviewListResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.CodeReviewResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.GradingFeedbackResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.EditGradingFeedbackRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.AddGradingFeedbackCommentRequest;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.UpdateCodeReviewSummaryRequest;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Pins the exact snake_case keys of the code review bodies, requests and answers (CR-30). */
class CodeReviewWireContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Test
    void requestsRoundTripUsingOnlySnakeCaseKeys() {
        CreateCodeCommentRequest create = new CreateCodeCommentRequest("src/Main.java", 1, 2, "Rename it.",
                "int total = 0;");
        String createWire = JSON.writeValueAsString(create);
        assertThat(JSON.readTree(createWire).propertyNames()).containsExactlyInAnyOrder(
                "path", "start_line", "end_line", "body", "suggestion");
        assertThat(JSON.readValue(createWire, CreateCodeCommentRequest.class)).isEqualTo(create);

        EditCodeCommentRequest edit = new EditCodeCommentRequest(2, 3, "Better.", null);
        String editWire = JSON.writeValueAsString(edit);
        assertThat(JSON.readTree(editWire).propertyNames()).containsExactlyInAnyOrder(
                "start_line", "end_line", "body", "suggestion");
        assertThat(JSON.readValue(editWire, EditCodeCommentRequest.class)).isEqualTo(edit);

        EditPublishedCodeCommentRequest editPublished = new EditPublishedCodeCommentRequest(2, 3, "Better.", null, 1);
        String editPublishedWire = JSON.writeValueAsString(editPublished);
        assertThat(JSON.readTree(editPublishedWire).propertyNames()).containsExactlyInAnyOrder(
                "start_line", "end_line", "body", "suggestion", "expected_revision");
        assertThat(JSON.readValue(editPublishedWire, EditPublishedCodeCommentRequest.class)).isEqualTo(editPublished);

        PublishCodeReviewRequest publish = new PublishCodeReviewRequest("Good work.");
        assertThat(JSON.readTree(JSON.writeValueAsString(publish)).propertyNames()).containsExactly("summary");
    }

    @Test
    void answersExposeOnlySnakeCaseKeysForReviewsAndComments() {
        CodeCommentResponse comment = new CodeCommentResponse(UUID.randomUUID(), "src/Main.java", 1, 2, "Rename it.",
                null, NOW, NOW, 1, NOW, null);
        String commentWire = JSON.writeValueAsString(comment);
        assertThat(JSON.readTree(commentWire).propertyNames()).containsExactlyInAnyOrder("comment_id", "path",
                "start_line", "end_line", "body", "suggestion", "created_at", "updated_at", "revision",
                "edited_at", "retracted_at");

        CodeReviewResponse review = new CodeReviewResponse(UUID.randomUUID(), "a".repeat(40), "professor-1",
                "PUBLISHED", null, NOW, NOW, NOW, List.of(comment));
        String reviewWire = JSON.writeValueAsString(review);
        assertThat(JSON.readTree(reviewWire).propertyNames()).containsExactlyInAnyOrder("review_id",
                "submission_sha", "reviewer_id", "state", "summary", "created_at", "updated_at", "published_at",
                "comments");
        assertThat(JSON.readValue(reviewWire, CodeReviewResponse.class)).isEqualTo(review);

        CodeReviewListResponse list = new CodeReviewListResponse(List.of(review), null);
        assertThat(JSON.readTree(JSON.writeValueAsString(list)).propertyNames())
                .containsExactlyInAnyOrder("published", "draft", "grading_feedback", "summaries");

        UUID summaryId = UUID.randomUUID();
        UUID commentId = UUID.randomUUID();
        CreateCodeReviewSummaryRequest createSummary = new CreateCodeReviewSummaryRequest("Naming",
                "Group these comments.", List.of(commentId));
        String createSummaryWire = JSON.writeValueAsString(createSummary);
        assertThat(JSON.readTree(createSummaryWire).propertyNames())
                .containsExactlyInAnyOrder("title", "body", "comment_ids");
        assertThat(JSON.readValue(createSummaryWire, CreateCodeReviewSummaryRequest.class)).isEqualTo(createSummary);

        UpdateCodeReviewSummaryRequest updateSummary = new UpdateCodeReviewSummaryRequest("Naming",
                "Updated group.", List.of(commentId), 1);
        String updateSummaryWire = JSON.writeValueAsString(updateSummary);
        assertThat(JSON.readTree(updateSummaryWire).propertyNames())
                .containsExactlyInAnyOrder("title", "body", "comment_ids", "expected_version");
        assertThat(JSON.readValue(updateSummaryWire, UpdateCodeReviewSummaryRequest.class)).isEqualTo(updateSummary);

        CodeReviewSummary domainSummary = new CodeReviewSummary(summaryId, "attempt-1", "professor-1", "Naming",
                "Group these comments.", 1, NOW, NOW, List.of(commentId));
        CodeReviewSummaryResponse teacherSummary = CodeReviewSummaryResponse.from(domainSummary);
        String teacherSummaryWire = JSON.writeValueAsString(teacherSummary);
        assertThat(JSON.readTree(teacherSummaryWire).propertyNames()).containsExactlyInAnyOrder("summary_id",
                "author_id", "title", "body", "version", "created_at", "updated_at", "comment_ids");
        assertThat(JSON.readValue(teacherSummaryWire, CodeReviewSummaryResponse.class)).isEqualTo(teacherSummary);

        MyCodeReviewSummaryResponse studentSummary = MyCodeReviewSummaryResponse.from(domainSummary);
        String studentSummaryWire = JSON.writeValueAsString(studentSummary);
        assertThat(JSON.readTree(studentSummaryWire).propertyNames()).containsExactlyInAnyOrder("summary_id",
                "title", "body", "created_at", "updated_at", "comment_ids");
        assertThat(JSON.readTree(studentSummaryWire).has("author_id")).isFalse();
        assertThat(JSON.readValue(studentSummaryWire, MyCodeReviewSummaryResponse.class)).isEqualTo(studentSummary);

        MyCodeReviewsResponse studentResponse = new MyCodeReviewsResponse(List.of(), List.of(studentSummary));
        assertThat(JSON.readTree(JSON.writeValueAsString(studentResponse)).propertyNames())
                .containsExactlyInAnyOrder("published", "summaries");

        UUID reviewId = UUID.randomUUID();
        CodeReview domainReview = new CodeReview(reviewId, "attempt-1", "a".repeat(40), "professor-1",
                CodeReview.State.PUBLISHED, "Summary", NOW, NOW, NOW);
        CodeComment kept = new CodeComment(UUID.randomUUID(), reviewId, "src/Main.java", 1, 2, "Edited.", null,
                NOW, NOW, 1, NOW, null);
        CodeComment retracted = new CodeComment(UUID.randomUUID(), reviewId, "src/Main.java", 3, 4, "Hidden.", null,
                NOW, NOW, 1, null, NOW);
        MyCodeReviewResponse studentReview = MyCodeReviewResponse.from(new ReviewThread(domainReview,
                List.of(kept, retracted)));
        assertThat(studentReview.comments()).hasSize(1);
        assertThat(studentReview.comments().get(0).body()).isEqualTo("Edited.");
        String myCommentWire = JSON.writeValueAsString(studentReview.comments().get(0));
        assertThat(JSON.readTree(myCommentWire).propertyNames()).containsExactlyInAnyOrder("comment_id", "path",
                "start_line", "end_line", "body", "suggestion", "revision", "edited_at", "retracted_at");
        assertThat(JSON.readValue(myCommentWire, MyCodeCommentResponse.class))
                .isEqualTo(studentReview.comments().get(0));
    }

    @Test
    void gradingFeedbackAndEveryNestedProjectionUseOnlyTheExplicitSnakeCaseContract() {
        var comment = new GradingFeedbackResponse.Comment(UUID.randomUUID(), "code_quality", "Main.java", 1, 2, "Guidance");
        var criterion = new GradingFeedbackResponse.Criterion("code_quality", "Review naming");
        var content = new GradingFeedbackResponse.Content("Summary", List.of(criterion), List.of(comment));
        var published = new GradingFeedbackResponse(UUID.randomUUID(), BigDecimal.valueOf(62), "AUTOMATIC", true, 2, NOW, content);
        var draft = new GradingFeedbackResponse.Draft(published.feedbackId(), 2, content);
        var view = new GradingFeedbackResponse.View(published, draft);
        var tree = JSON.readTree(JSON.writeValueAsString(view));
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("published", "draft");
        assertThat(tree.path("published").propertyNames()).containsExactlyInAnyOrder("feedback_id", "grade", "origin",
                "teacher_modified", "revision", "published_at", "content");
        assertThat(tree.path("draft").propertyNames()).containsExactlyInAnyOrder("feedback_id", "base_revision", "content");
        assertThat(tree.path("published").path("content").propertyNames())
                .containsExactlyInAnyOrder("summary", "criteria", "comments", "language");
        assertThat(tree.path("published").path("content").path("comments").get(0).propertyNames())
                .containsExactlyInAnyOrder("comment_id", "criterion_id", "path", "start_line", "end_line", "body");
        assertThat(tree.path("published").path("content").path("criteria").get(0).propertyNames())
                .containsExactlyInAnyOrder("criterion_id", "feedback", "scoring_guidance");
        assertThat(JSON.readValue(JSON.writeValueAsString(view), GradingFeedbackResponse.View.class)).isEqualTo(view);
        var edits = new EditGradingFeedbackRequest(null, Map.of("code_quality", "New explanation"),
                Map.of(comment.commentId(), "New body"), Set.of());
        assertThat(JSON.readTree(JSON.writeValueAsString(edits)).propertyNames()).containsExactlyInAnyOrder("summary",
                "criterion_feedback", "comment_bodies", "removed_comments");
        assertThat(JSON.readValue(JSON.writeValueAsString(edits), EditGradingFeedbackRequest.class)).isEqualTo(edits);
        var added = new AddGradingFeedbackCommentRequest("code_quality", "Main.java", 1, 2, "Teacher observation");
        assertThat(JSON.readTree(JSON.writeValueAsString(added)).propertyNames())
                .containsExactlyInAnyOrder("criterion_id", "path", "start_line", "end_line", "body");
        assertThat(JSON.readValue(JSON.writeValueAsString(added), AddGradingFeedbackCommentRequest.class)).isEqualTo(added);
    }
}

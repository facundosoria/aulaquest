package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewAnchorPreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeValidationProblem;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Preview of the anchor identity without persisting anything. */
class ReviewAnchorPreviewTest {

    private final ReviewChallengePreviewService service = new ReviewChallengePreviewService(new ObjectMapper());

    @Test
    void missingContentReportsProblem() {
        ReviewAnchorPreviewResponse response = service.anchorPreview(null, "src/Main.java", "NEW", 1, 1);

        assertFalse(response.getValid());
        assertNull(response.getDiffHash());
        assertNull(response.getFingerprint());
        assertEquals(1, response.getProblems().size());
        assertEquals("content", response.getProblems().get(0).field());
    }

    @Test
    void blankFilePathReportsProblem() {
        ReviewChallengeRequest content = validContent();
        ReviewAnchorPreviewResponse response = service.anchorPreview(content, "   ", "NEW", 1, 1);

        assertFalse(response.getValid());
        assertTrue(response.getProblems().stream()
                .anyMatch(p -> "anchor.file_path".equals(p.field())));
    }

    @Test
    void sideOtherThanOldOrNewReportsProblem() {
        ReviewChallengeRequest content = validContent();
        ReviewAnchorPreviewResponse response = service.anchorPreview(content, "src/Main.java", "LEFT", 1, 1);

        assertFalse(response.getValid());
        assertTrue(response.getProblems().stream()
                .anyMatch(p -> "anchor.side".equals(p.field())));
    }

    @Test
    void startLineBelowOneReportsProblem() {
        ReviewChallengeRequest content = validContent();
        ReviewAnchorPreviewResponse response = service.anchorPreview(content, "src/Main.java", "NEW", 0, 1);

        assertFalse(response.getValid());
        assertTrue(response.getProblems().stream()
                .anyMatch(p -> "anchor.start_line".equals(p.field())));
    }

    @Test
    void endLineBelowStartLineReportsProblem() {
        ReviewChallengeRequest content = validContent();
        ReviewAnchorPreviewResponse response = service.anchorPreview(content, "src/Main.java", "NEW", 5, 1);

        assertFalse(response.getValid());
        assertTrue(response.getProblems().stream()
                .anyMatch(p -> "anchor.end_line".equals(p.field())));
    }

    @Test
    void validAnchorReturnsHashAndFingerprint() {
        ReviewChallengeRequest content = validContent();
        ReviewAnchorPreviewResponse response = service.anchorPreview(content, "src/Main.java", "NEW", 1, 2);

        assertTrue(response.getValid(), () -> "unexpected problems: " + response.getProblems());
        assertNotNull(response.getDiffHash());
        assertNotNull(response.getFingerprint());
        assertTrue(response.getProblems().isEmpty());
    }

    @Test
    void validOldAnchorReturnsHashAndFingerprint() {
        ReviewChallengeRequest content = validContent();
        ReviewAnchorPreviewResponse oldResponse = service.anchorPreview(content, "src/Main.java", "OLD", 2, 2);
        ReviewAnchorPreviewResponse newResponse = service.anchorPreview(content, "src/Main.java", "NEW", 2, 2);

        assertTrue(oldResponse.getValid(), () -> "unexpected problems: " + oldResponse.getProblems());
        assertNotNull(oldResponse.getDiffHash());
        assertNotNull(oldResponse.getFingerprint());
        assertNotNull(newResponse.getFingerprint());
        assertNotEquals(newResponse.getFingerprint(), oldResponse.getFingerprint());
    }

    private ReviewChallengeRequest validContent() {
        ReviewChallengeRequest.FileInput file = ReviewChallengeRequest.FileInput.builder()
                .path("src/Main.java")
                .originalContent("line 1\nline 2\n")
                .modifiedContent("line 1\nline 2 changed\n")
                .build();
        return ReviewChallengeRequest.builder()
                .title("Review")
                .statement("Find the issue")
                .language("JAVA")
                .files(List.of(file))
                .build();
    }

    @Test
    void problemHasIndexFieldAndMessage() {
        ReviewChallengeValidationProblem problem = new ReviewChallengeValidationProblem(0, "anchor.file_path", "is required");
        assertEquals(0, problem.index());
        assertEquals("anchor.file_path", problem.field());
        assertEquals("is required", problem.message());
    }
}

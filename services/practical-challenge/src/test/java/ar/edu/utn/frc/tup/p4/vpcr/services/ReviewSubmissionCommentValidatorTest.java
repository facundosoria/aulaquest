package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Contract tests for comment anchors on the served diff. */
class ReviewSubmissionCommentValidatorTest {

    @Test
    void acceptsARangeWhoseEndpointsExistInDifferentHunks() {
        FileDiff file = new FileDiff("A.java", DiffStatus.MODIFIED, List.of(
                new Hunk(1, 1, 1, 1, List.of(new DiffLine(DiffLineType.CONTEXT, "first", 1, 1))),
                new Hunk(10, 1, 10, 1, List.of(new DiffLine(DiffLineType.CONTEXT, "last", 10, 10)))),
                List.of(), 2, 2);
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        ReviewCommentInput comment = ReviewCommentInput.builder()
                .targetType("FILE").filePath("A.java").startLine(1).endLine(10).side("NEW")
                .severity("MAJOR").body("Review this range").build();

        new ReviewSubmissionCommentValidator("FILE").validate(comment, 0, Map.of("A.java", file), problems);

        assertTrue(problems.isEmpty());
    }

    @Test
    void rejectsMissingSeverity() {
        FileDiff file = new FileDiff("A.java", DiffStatus.MODIFIED, List.of(
                new Hunk(1, 1, 1, 1, List.of(new DiffLine(DiffLineType.CONTEXT, "c", 1, 1)))),
                List.of(), 2, 2);
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        ReviewCommentInput comment = ReviewCommentInput.builder()
                .targetType("FILE").filePath("A.java").startLine(1).endLine(1).side("NEW")
                .body("Review this").build();

        new ReviewSubmissionCommentValidator("FILE").validate(comment, 0, Map.of("A.java", file), problems);

        assertTrue(problems.stream().anyMatch(p -> "comments[0].severity".equals(p.field())
                && "is required".equals(p.message())));
    }
}

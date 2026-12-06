package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Unit tests for the equal-weight VPCR matcher. */
class ReviewSubmissionMatcherTest {
    private static final String FILE = "src/main/java/Discount.java";

    @Test
    void gradesEveryExpectedFindingAsFullQuality() {
        List<ReviewExpectedFindingEntity> findings = List.of(
                finding("MAJOR", anchor("NEW", 3, 3)),
                finding("MINOR", anchor("OLD", 3, 3)),
                finding("BLOCKER", anchor("NEW", 8, 9)),
                finding("SUGGESTION", anchor("NEW", 12, 12)));
        List<ReviewCommentEntity> comments = List.of(
                comment("FILE", FILE, "NEW", 3, 3),
                comment("FILE", FILE, "OLD", 3, 3),
                comment("FILE", FILE, "NEW", 8, 9),
                comment("FILE", FILE, "NEW", 12, 12));

        var outcome = ReviewSubmissionMatcher.grade(findings, comments);

        assertEquals(new BigDecimal("100.00"), outcome.quality());
        assertEquals(4, outcome.matched());
        assertEquals(4, outcome.total());
    }

    @Test
    void gradesPartialCoverageWithEqualWeights() {
        List<ReviewExpectedFindingEntity> findings = List.of(
                finding("BLOCKER", anchor("NEW", 1, 1)),
                finding("MAJOR", anchor("NEW", 2, 2)),
                finding("MINOR", anchor("NEW", 3, 3)),
                finding("SUGGESTION", anchor("NEW", 4, 4)));
        List<ReviewCommentEntity> comments = List.of(
                comment("FILE", FILE, "NEW", 1, 1),
                comment("FILE", FILE, "NEW", 3, 3));

        var outcome = ReviewSubmissionMatcher.grade(findings, comments);

        assertEquals(new BigDecimal("50.00"), outcome.quality());
        assertEquals(2, outcome.matched());
    }

    @Test
    void aSingleCommentCreditsOnlyOneFinding() {
        List<ReviewExpectedFindingEntity> findings = List.of(
                finding("MAJOR", anchor("NEW", 3, 3)),
                finding("MINOR", anchor("NEW", 4, 4)));

        var outcome = ReviewSubmissionMatcher.grade(findings,
                List.of(comment("FILE", FILE, "NEW", 3, 4)));

        assertEquals(1, outcome.matched());
        assertEquals(1, outcome.matchedCommentIds().size());
        assertEquals(new BigDecimal("50.00"), outcome.quality());
    }

    @Test
    void separateCommentsCreditSeparateFindings() {
        List<ReviewExpectedFindingEntity> findings = List.of(
                finding("MAJOR", anchor("NEW", 3, 3)),
                finding("MINOR", anchor("NEW", 4, 4)));

        var outcome = ReviewSubmissionMatcher.grade(findings, List.of(
                comment("FILE", FILE, "NEW", 3, 3),
                comment("FILE", FILE, "NEW", 4, 4)));

        assertEquals(2, outcome.matched());
        assertEquals(2, outcome.matchedCommentIds().size());
        assertEquals(new BigDecimal("100.00"), outcome.quality());
    }

    @Test
    void gradesNoMatchesAsZero() {
        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding("MAJOR", anchor("NEW", 3, 3))),
                List.of(comment("FILE", FILE, "OLD", 10, 10)));

        assertEquals(new BigDecimal("0.00"), outcome.quality());
    }

    @Test
    void extraCommentsDoNotReduceQuality() {
        List<ReviewExpectedFindingEntity> findings = List.of(finding("MAJOR", anchor("NEW", 3, 3)));
        List<ReviewCommentEntity> comments = List.of(
                comment("FILE", FILE, "NEW", 3, 3),
                comment("FILE", FILE, "NEW", 20, 20),
                comment("FILE", FILE, "OLD", 30, 30));

        var outcome = ReviewSubmissionMatcher.grade(findings, comments);

        assertEquals(new BigDecimal("100.00"), outcome.quality());
    }

    @Test
    void matchesTheOldSide() {
        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding("MAJOR", anchor("OLD", 3, 3))),
                List.of(comment("FILE", FILE, "OLD", 3, 3)));

        assertEquals(1, outcome.matched());
    }

    @Test
    void matchesTheNewSide() {
        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding("MAJOR", anchor("NEW", 3, 3))),
                List.of(comment("FILE", FILE, "NEW", 3, 3)));

        assertEquals(1, outcome.matched());
    }

    @Test
    void matchesAnyAnchorOfAFinding() {
        ReviewExpectedFindingEntity finding = finding("MAJOR",
                anchor("NEW", 1, 1), anchor("NEW", 5, 5));

        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding),
                List.of(comment("FILE", FILE, "NEW", 5, 5)));

        assertEquals(1, outcome.matched());
    }

    @Test
    void doesNotUsePullRequestMessageComments() {
        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding("MAJOR", anchor("NEW", 3, 3))),
                List.of(comment("PR_MESSAGE", null, null, null, null)));

        assertEquals(0, outcome.matched());
        assertEquals(new BigDecimal("0.00"), outcome.quality());
    }

    @Test
    void rejectsACommentThatIsWiderThanTheAnchorTolerance() {
        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding("MAJOR", anchor("NEW", 3, 3))),
                List.of(comment("FILE", FILE, "NEW", 1, 10)));

        assertEquals(0, outcome.matched());
    }

    @Test
    void acceptsACommentWithinTheAnchorTolerance() {
        var outcome = ReviewSubmissionMatcher.grade(
                List.of(finding("MAJOR", anchor("NEW", 3, 5))),
                List.of(comment("FILE", FILE, "NEW", 4, 6)));

        assertEquals(1, outcome.matched());
    }

    @Test
    void rejectsContentWithoutExpectedFindings() {
        assertThrows(VpcrValidationException.class,
                () -> ReviewSubmissionMatcher.grade(List.of(), List.of()));
    }

    private static ReviewExpectedFindingEntity finding(String severity,
            ReviewExpectedFindingAnchorEntity... anchors) {
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder()
                .id(UUID.randomUUID())
                .title("Finding")
                .severity(severity)
                .filePath(FILE)
                .build();
        for (int position = 0; position < anchors.length; position++) {
            ReviewExpectedFindingAnchorEntity anchor = anchors[position];
            anchor.setFinding(finding);
            anchor.setPosition(position);
            finding.getAnchors().add(anchor);
        }
        return finding;
    }

    private static ReviewExpectedFindingAnchorEntity anchor(String side, int startLine, int endLine) {
        return ReviewExpectedFindingAnchorEntity.builder()
                .side(side)
                .startLine(startLine)
                .endLine(endLine)
                .diffHash("vpcr-diff-v1:sha256:" + "0".repeat(64))
                .fingerprint("vpcr-anchor-v1:sha256:" + "0".repeat(64))
                .stale(false)
                .build();
    }

    private static ReviewCommentEntity comment(String targetType, String filePath, String side,
            Integer startLine, Integer endLine) {
        return ReviewCommentEntity.builder()
                .id(UUID.randomUUID())
                .targetType(targetType)
                .filePath(filePath)
                .side(side)
                .startLine(startLine)
                .endLine(endLine)
                .severity("MINOR")
                .body("Comment")
                .build();
    }
}

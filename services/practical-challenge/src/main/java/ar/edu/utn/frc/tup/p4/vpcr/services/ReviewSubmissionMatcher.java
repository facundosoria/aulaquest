package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Matches a submitted VPCR review against the expected findings of its content version. */
@SuppressWarnings("PMD.CommentSize")
final class ReviewSubmissionMatcher {
    /** Version of the matching algorithm, persisted with the grade. */
    static final String ALGORITHM_VERSION = "vpcr-auto-v1";

    /** Maximum number of extra lines a comment may cover beyond its matched anchor. */
    static final int RANGE_TOLERANCE_LINES = 2;

    /** File comment target. */
    private static final String FILE_TARGET = "FILE";

    /** Maximum quality value. */
    private static final BigDecimal MAX_QUALITY = BigDecimal.valueOf(100);

    /** Scale used for the published quality. */
    private static final int QUALITY_SCALE = 2;

    private ReviewSubmissionMatcher() {
    }

    /**
     * Grades a submission against the expected findings.
     * @param findings expected findings of the pinned content version
     * @param comments persisted submission comments
     * @return matched findings and the equal-weight quality
     */
    static Outcome grade(List<ReviewExpectedFindingEntity> findings, List<ReviewCommentEntity> comments) {
        List<ReviewExpectedFindingEntity> expected = findings == null ? List.of() : findings;
        if (expected.isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_SUBMISSION_INVALID,
                    "The VPCR content has no expected findings");
        }
        List<ReviewCommentEntity> submitted = comments == null ? List.of() : comments;
        List<UUID> expectedIds = new ArrayList<>();
        List<UUID> matchedFindingIds = new ArrayList<>();
        Set<UUID> matchedCommentIds = new LinkedHashSet<>();
        Set<UUID> usedCommentIds = new LinkedHashSet<>();
        for (ReviewExpectedFindingEntity finding : expected) {
            expectedIds.add(finding.getId());
            for (ReviewCommentEntity comment : submitted) {
                if (usedCommentIds.contains(comment.getId())) {
                    continue;
                }
                if (matches(finding, comment)) {
                    matchedFindingIds.add(finding.getId());
                    matchedCommentIds.add(comment.getId());
                    usedCommentIds.add(comment.getId());
                    break;
                }
            }
        }
        int matched = matchedFindingIds.size();
        int total = expected.size();
        BigDecimal quality = MAX_QUALITY.multiply(BigDecimal.valueOf(matched))
                .divide(BigDecimal.valueOf(total), QUALITY_SCALE, RoundingMode.HALF_UP);
        return new Outcome(quality, matched, total, List.copyOf(expectedIds),
                List.copyOf(matchedFindingIds), List.copyOf(matchedCommentIds));
    }

    private static boolean matches(ReviewExpectedFindingEntity finding, ReviewCommentEntity comment) {
        if (!FILE_TARGET.equals(comment.getTargetType())
                || comment.getFilePath() == null
                || comment.getSide() == null
                || comment.getStartLine() == null
                || comment.getEndLine() == null
                || comment.getStartLine() > comment.getEndLine()) {
            return false;
        }
        for (ReviewExpectedFindingAnchorEntity anchor : finding.getAnchors()) {
            if (Objects.equals(anchor.getSide(), comment.getSide())
                    && Objects.equals(finding.getFilePath(), comment.getFilePath())
                    && overlaps(anchor, comment)) {
                return true;
            }
        }
        return false;
    }

    private static boolean overlaps(ReviewExpectedFindingAnchorEntity anchor, ReviewCommentEntity comment) {
        if (anchor.getStartLine() == null || anchor.getEndLine() == null) {
            return false;
        }
        int commentStart = comment.getStartLine();
        int commentEnd = comment.getEndLine();
        int anchorStart = anchor.getStartLine();
        int anchorEnd = anchor.getEndLine();
        boolean intersects = commentStart <= anchorEnd && anchorStart <= commentEnd;
        if (!intersects) {
            return false;
        }
        int commentLength = commentEnd - commentStart + 1;
        int anchorLength = anchorEnd - anchorStart + 1;
        return commentLength <= anchorLength + RANGE_TOLERANCE_LINES;
    }

    /** Result of one automatic matching pass.
     * @param quality equal-weight quality from 0.00 to 100.00
     * @param matched number of expected findings that matched
     * @param total number of expected findings
     * @param expectedFindingIds identities of all expected findings
     * @param matchedFindingIds identities of the matched expected findings
     * @param matchedCommentIds identities of the comments that matched
     */
    record Outcome(
            BigDecimal quality,
            int matched,
            int total,
            List<UUID> expectedFindingIds,
            List<UUID> matchedFindingIds,
            List<UUID> matchedCommentIds) {
    }
}

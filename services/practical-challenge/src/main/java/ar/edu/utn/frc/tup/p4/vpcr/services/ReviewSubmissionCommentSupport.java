package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;

import java.util.List;
import java.util.Map;

/** Normalizes and validates one VPCR review comment. */
final class ReviewSubmissionCommentSupport {
    /** Text normalizer. */
    private final ReviewSubmissionCommentNormalizer normalizer;
    /** Comment validator. */
    private final ReviewSubmissionCommentValidator validator;

    ReviewSubmissionCommentSupport(String target) {
        this.normalizer = new ReviewSubmissionCommentNormalizer("\n");
        this.validator = new ReviewSubmissionCommentValidator(target);
    }

    void normalize(ReviewCommentInput comment) {
        if (comment == null) {
            return;
        }
        comment.setTargetType(defaultTarget(comment.getTargetType() == null ? null : normalizeValue(comment.getTargetType())));
        comment.setFilePath(normalizer.normalizeNullable(comment.getFilePath()));
        comment.setSide(normalizer.normalizeNullable(comment.getSide()));
        comment.setPrPart(normalizer.normalizeNullable(comment.getPrPart()));
        comment.setBranchRole(normalizer.normalizeNullable(comment.getBranchRole()));
        comment.setSeverity(normalizer.normalizeNullable(comment.getSeverity()));
        comment.setBody(normalizer.normalizeNullable(comment.getBody()));
        comment.setSuggestedFix(normalizer.normalizeNullable(comment.getSuggestedFix()));
    }

    void validate(ReviewCommentInput comment, int index, Map<String, FileDiff> files,
            List<ReviewChallengeValidationProblem> problems) {
        validator.validate(comment, index, files, problems);
    }

    String defaultTarget(String targetType) {
        return validator.defaultTarget(targetType);
    }

    String normalizeValue(String value) {
        return normalizer.normalize(value);
    }
}

package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Creates the stable hash used for VPCR submission idempotency. */
final class ReviewSubmissionHashSupport {
    /** Text normalizer. */
    private final ReviewSubmissionCommentNormalizer normalizer;

    ReviewSubmissionHashSupport(ReviewSubmissionCommentNormalizer commentNormalizer) {
        this.normalizer = commentNormalizer;
    }

    String contentHash(ReviewSubmissionRequest request) {
        StringBuilder canonical = new StringBuilder();
        append(canonical, request.getDecision());
        append(canonical, request.getSummary());
        request.getComments().forEach(comment -> {
            if (comment == null) {
                append(canonical, "NULL_COMMENT");
                return;
            }
            append(canonical, comment.getTargetType());
            append(canonical, comment.getFilePath());
            append(canonical, comment.getStartLine());
            append(canonical, comment.getEndLine());
            append(canonical, comment.getSide());
            append(canonical, comment.getPrPart());
            append(canonical, comment.getBranchRole());
            append(canonical, comment.getSeverity());
            append(canonical, comment.getBody());
            append(canonical, comment.getSuggestedFix());
        });
        try {
            byte[] bytes = canonical.toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private void append(StringBuilder canonical, Object value) {
        String normalized = normalizer.normalize(value == null ? null : value.toString());
        canonical.append(normalized.getBytes(StandardCharsets.UTF_8).length).append(':').append(normalized);
    }
}

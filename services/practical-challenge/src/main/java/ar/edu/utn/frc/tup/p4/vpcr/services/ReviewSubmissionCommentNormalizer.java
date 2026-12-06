package ar.edu.utn.frc.tup.p4.vpcr.services;

/** Normalizes text values used by a VPCR review comment. */
final class ReviewSubmissionCommentNormalizer {
    /** Canonical line break. */
    private final String lineBreak;

    ReviewSubmissionCommentNormalizer(String canonicalLineBreak) {
        this.lineBreak = canonicalLineBreak;
    }

    String normalize(String value) {
        return value == null ? "" : value.replace("\r\n", lineBreak).replace("\r", lineBreak).trim();
    }

    String normalizeNullable(String value) {
        return value == null ? null : normalize(value);
    }
}

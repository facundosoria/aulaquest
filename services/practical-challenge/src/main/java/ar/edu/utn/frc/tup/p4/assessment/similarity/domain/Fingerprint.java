package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

/**
 * One selected k-gram of a submission.
 *
 * @param hash hash of the k tokens
 * @param file index of the file in {@link FingerprintSet#files()}
 * @param startLine first line of the k-gram
 * @param endLine last line of the k-gram
 * @param token position of the first token of the k-gram in its file, so matches can be chained into stretches
 */
@SuppressWarnings("PMD.CommentSize")
public record Fingerprint(long hash, int file, int startLine, int endLine, int token) {
}

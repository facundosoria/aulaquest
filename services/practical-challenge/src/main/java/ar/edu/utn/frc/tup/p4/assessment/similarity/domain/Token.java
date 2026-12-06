package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

/**
 * A normalized token with the line it starts on.
 *
 * @param hash hash of the normalized form: identifiers, strings and numbers collapse into one class each
 * @param line one-based line of the token in the original file
 */
@SuppressWarnings("PMD.CommentSize")
public record Token(long hash, int line) {
}

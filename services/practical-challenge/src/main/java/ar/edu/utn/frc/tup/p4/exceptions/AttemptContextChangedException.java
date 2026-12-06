package ar.edu.utn.frc.tup.p4.exceptions;

import java.util.List;

/**
 * Thrown when the challenge changed between preparing and persisting an attempt binding.
 *
 * <p>It is a client-visible conflict of context, not a repository failure: the fields name what
 * moved (course, repository, certificate, statement or reference) so the caller can retry with the
 * current challenge instead of receiving a generic 409.
 */
@SuppressWarnings("PMD.CommentSize")
public class AttemptContextChangedException extends RuntimeException {

    /** Explicit serial version for the exception contract. */
    private static final long serialVersionUID = 1L;

    /** Bounded names of the facts that no longer match. */
    private final List<String> fields;

    /**
     * Creates the conflict.
     * @param message safe description
     * @param changedFields the facts that differ
     */
    public AttemptContextChangedException(String message, List<String> changedFields) {
        super(message);
        this.fields = List.copyOf(changedFields);
    }

    /**
     * Names of the facts that no longer match the prepared attempt.
     * @return bounded field names
     */
    public List<String> getFields() {
        return fields;
    }
}

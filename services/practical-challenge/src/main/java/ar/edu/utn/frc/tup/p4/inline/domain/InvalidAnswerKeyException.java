package ar.edu.utn.frc.tup.p4.inline.domain;

import java.util.List;

/**
 * Thrown when the answer key of an inline challenge cannot be read or does
 * not match its source. It carries every problem found.
 */
public class InvalidAnswerKeyException extends RuntimeException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * The problems found in the answer key.
     */
    private final List<String> problems;

    /**
     * Creates the exception with the problems found.
     * @param found the problems found in the answer key
     */
    public InvalidAnswerKeyException(List<String> found) {
        super("The answer key is invalid: " + String.join("; ", found));
        this.problems = List.copyOf(found);
    }

    /**
     * Returns the problems found in the answer key.
     * @return the problems, never empty
     */
    public List<String> getProblems() {
        return problems;
    }
}

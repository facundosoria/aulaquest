package ar.edu.utn.frc.tup.p4.refactoring.domain;

import java.util.List;

/**
 * Raised when {@code tests/refactoring.yml} is not a valid policy manifest.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidFieldNameMatchingMethodName"})
public class InvalidRefactoringPolicyException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Human-readable problems found in the manifest.
     */
    private final List<String> problems;

    /**
     * Creates the failure.
     * @param invalidProblems why the manifest is not valid
     */
    public InvalidRefactoringPolicyException(List<String> invalidProblems) {
        super(String.join("; ", invalidProblems));
        this.problems = List.copyOf(invalidProblems);
    }

    /**
     * The problems found in the manifest.
     * @return the problems, never empty
     */
    public List<String> problems() {
        return problems;
    }
}

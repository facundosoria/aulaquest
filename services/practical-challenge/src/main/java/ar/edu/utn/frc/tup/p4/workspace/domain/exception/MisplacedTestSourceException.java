package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import java.util.List;

/**
 * A test source was written outside the directories where the selected project
 * layout keeps its visible tests and outside the tests tree. The tests reveal the
 * expected behavior, so they are accepted only there; anywhere else (the starter
 * included) they would leak.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings("PMD.AvoidLiteralsInIfCondition")
public class MisplacedTestSourceException extends WorkspaceException {

    /**
     * Serialization version of the exception.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception naming the test sources that sit outside the directories
     * the layout reads and the directory the professor should use instead.
     * @param misplaced the repository paths of the offending test sources
     * @param visibleTestDirectories the visible test directories the layout accepts
     */
    public MisplacedTestSourceException(List<String> misplaced, List<String> visibleTestDirectories) {
        super(message(misplaced, visibleTestDirectories));
    }

    private static String message(List<String> misplaced, List<String> visibleTestDirectories) {
        return "Test sources must live under " + acceptedDirectory(visibleTestDirectories)
                + " or the tests tree, never outside it; misplaced: " + String.join(", ", misplaced);
    }

    private static String acceptedDirectory(List<String> visibleTestDirectories) {
        if (visibleTestDirectories == null || visibleTestDirectories.isEmpty()) {
            return "the visible tests directory";
        }
        if (visibleTestDirectories.size() == 1) {
            return "the visible tests directory (" + visibleTestDirectories.get(0) + ")";
        }
        return "one of the visible tests directories (" + String.join(", ", visibleTestDirectories) + ")";
    }
}

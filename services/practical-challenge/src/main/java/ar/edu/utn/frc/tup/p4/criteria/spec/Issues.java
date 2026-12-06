package ar.edu.utn.frc.tup.p4.criteria.spec;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Collector of the errors and warnings found while reading and validating a rubric document.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidFieldNameMatchingMethodName", "PMD.CommentSize"})
public final class Issues {

    /** Problems that make the document invalid. */
    private final List<FieldIssue> errors = new ArrayList<>();

    /** Problems that leave the document valid. */
    private final List<FieldIssue> warnings = new ArrayList<>();

    /**
     * Records an error.
     * @param path path of the field
     * @param code stable code
     * @param message explanation, in Spanish
     * @param params machine-readable details
     */
    public void error(String path, IssueCode code, String message, Map<String, Object> params) {
        errors.add(new FieldIssue(path, code, message, params));
    }

    /**
     * Records an error without details.
     * @param path path of the field
     * @param code stable code
     * @param message explanation, in Spanish
     */
    public void error(String path, IssueCode code, String message) {
        error(path, code, message, Map.of());
    }

    /**
     * Records a warning.
     * @param path path of the field
     * @param code stable code
     * @param message explanation, in Spanish
     * @param params machine-readable details
     */
    public void warning(String path, IssueCode code, String message, Map<String, Object> params) {
        warnings.add(new FieldIssue(path, code, message, params));
    }

    /**
     * The errors found so far.
     * @return an unmodifiable copy
     */
    public List<FieldIssue> errors() {
        return List.copyOf(errors);
    }

    /**
     * The warnings found so far.
     * @return an unmodifiable copy
     */
    public List<FieldIssue> warnings() {
        return List.copyOf(warnings);
    }

    /**
     * Whether any error was found.
     * @return true if the document is invalid
     */
    public boolean hasErrors() {
        return !errors.isEmpty();
    }
}

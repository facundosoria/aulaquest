package ar.edu.utn.frc.tup.p4.workspace.validation.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * One finding of the static validation of a template. It never carries the content of a file: only where the
 * problem is, a stable code, a fixed message and a hint to repair it.
 *
 * @param code stable code of the rule, for example {@code INV-003}
 * @param severity whether it blocks the certification (ERROR), warns (WARN) or only informs (INFO)
 * @param category what kind of problem it is
 * @param branch the template branch the path belongs to: {@code main} or {@code tests}; null when it is about both
 * @param path the repository relative path, null when the finding is not about one file
 * @param message fixed description of the problem
 * @param hint how to repair it
 * @param repairable whether the professor can fix it by editing the repository
 * @param params fixed machine-readable details of the finding, such as a component id or the code of another
 *        validator; never file content. Null when the rule has none
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record TemplateDiagnostic(String code, DiagnosticSeverity severity, DiagnosticCategory category,
        String branch, String path, String message, String hint, boolean repairable, Map<String, String> params) {

    /**
     * Copies the parameters so the finding stays immutable.
     * @param code the rule code
     * @param severity the severity
     * @param category the kind of problem
     * @param branch the branch of the path
     * @param path the path
     * @param message the fixed message
     * @param hint the repair hint
     * @param repairable whether the professor can fix it
     * @param params the parameters, may be null
     */
    @SuppressWarnings({"PMD.UnusedAssignment", "PMD.NullAssignment"})
    public TemplateDiagnostic {
        params = params == null || params.isEmpty() ? null : Map.copyOf(params);
    }

    /**
     * Builds a finding without parameters.
     * @param ruleCode the rule code
     * @param level the severity
     * @param kind the kind of problem
     * @param onBranch the branch of the path
     * @param onPath the path
     * @param text the fixed message
     * @param repair the repair hint
     * @param fixable whether the professor can fix it
     */
    public TemplateDiagnostic(String ruleCode, DiagnosticSeverity level, DiagnosticCategory kind, String onBranch,
            String onPath, String text, String repair, boolean fixable) {
        this(ruleCode, level, kind, onBranch, onPath, text, repair, fixable, null);
    }

    /**
     * Returns the same finding with parameters.
     * @param details the parameters
     * @return the finding carrying them
     */
    public TemplateDiagnostic withParams(Map<String, String> details) {
        return new TemplateDiagnostic(code, severity, category, branch, path, message, hint, repairable, details);
    }

    /**
     * Builds an ERROR about a path.
     * @param code the rule code
     * @param category the kind of problem
     * @param branch the branch of the path
     * @param path the path
     * @param message the fixed message
     * @param hint the repair hint
     * @return the diagnostic
     */
    public static TemplateDiagnostic error(String code, DiagnosticCategory category, String branch, String path,
            String message, String hint) {
        return new TemplateDiagnostic(code, DiagnosticSeverity.ERROR, category, branch, path, message, hint, true);
    }

    /**
     * Builds a WARN about a path.
     * @param code the rule code
     * @param category the kind of problem
     * @param branch the branch of the path
     * @param path the path
     * @param message the fixed message
     * @param hint the repair hint
     * @return the diagnostic
     */
    public static TemplateDiagnostic warn(String code, DiagnosticCategory category, String branch, String path,
            String message, String hint) {
        return new TemplateDiagnostic(code, DiagnosticSeverity.WARN, category, branch, path, message, hint, true);
    }

    /**
     * Builds an INFO about a path.
     * @param code the rule code
     * @param category the kind of problem
     * @param branch the branch of the path
     * @param path the path
     * @param message the fixed message
     * @return the diagnostic
     */
    public static TemplateDiagnostic info(String code, DiagnosticCategory category, String branch, String path,
            String message) {
        return new TemplateDiagnostic(code, DiagnosticSeverity.INFO, category, branch, path, message, null, false);
    }

    /**
     * Builds a finding with the severity the rule chose.
     * @param severity the severity
     * @param code the rule code
     * @param category the kind of problem
     * @param branch the branch of the path
     * @param path the path
     * @param message the fixed message
     * @param hint the repair hint
     * @return the diagnostic
     */
    public static TemplateDiagnostic of(DiagnosticSeverity severity, String code, DiagnosticCategory category,
            String branch, String path, String message, String hint) {
        return new TemplateDiagnostic(code, severity, category, branch, path, message, hint, true);
    }
}

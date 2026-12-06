package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the findings of the composition rules. A finding has a fixed message; what varies is the path and a few
 * parameters, which come from the manifest and are therefore cleaned before they leave the validation.
 */
@SuppressWarnings("PMD.CommentSize")
final class CompositionFindings {

    /** Longest parameter value kept. */
    private static final int MAX_VALUE = 100;

    private CompositionFindings() {
    }

    /**
     * Builds a finding on the public branch.
     * @param severity the severity
     * @param ruleCode the code of the rule
     * @param category the kind of problem
     * @param path the path the finding is about, null when it is about the composition as a whole
     * @param message the fixed message
     * @param hint how to repair it
     * @param params the parameters, as name and value pairs
     * @return the finding
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    static TemplateDiagnostic on(DiagnosticSeverity severity, String ruleCode, DiagnosticCategory category,
            String path, String message, String hint, String... params) {
        return TemplateDiagnostic.of(severity, ruleCode, category, TemplateTree.MAIN, path, message, hint)
                .withParams(params(params));
    }

    /**
     * Builds a finding on the private branch.
     * @param severity the severity
     * @param ruleCode the code of the rule
     * @param category the kind of problem
     * @param path the path the finding is about, null when it is about the evaluation as a whole
     * @param message the fixed message
     * @param hint how to repair it
     * @param params the parameters, as name and value pairs
     * @return the finding
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    static TemplateDiagnostic onTests(DiagnosticSeverity severity, String ruleCode, DiagnosticCategory category,
            String path, String message, String hint, String... params) {
        return TemplateDiagnostic.of(severity, ruleCode, category, TemplateTree.TESTS, path, message, hint)
                .withParams(params(params));
    }

    /**
     * Pairs names with cleaned values; a pair with a null value is left out.
     * @param pairs name, value, name, value...
     * @return the parameters
     */
    static Map<String, String> params(String... pairs) {
        Map<String, String> found = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            if (pairs[index + 1] != null) {
                found.put(pairs[index], clean(pairs[index + 1]));
            }
        }
        return found;
    }

    /**
     * Keeps only characters that cannot carry markup or control codes, and bounds the length.
     * @param value text taken from a file
     * @return the cleaned text
     */
    static String clean(String value) {
        StringBuilder out = new StringBuilder();
        for (int index = 0; index < value.length() && out.length() < MAX_VALUE; index++) {
            char current = value.charAt(index);
            boolean plain = current >= 'a' && current <= 'z' || current >= 'A' && current <= 'Z'
                    || current >= '0' && current <= '9' || current == '.' || current == '_' || current == '-'
                    || current == '/' || current == ' ';
            out.append(plain ? current : '?');
        }
        return out.toString();
    }
}

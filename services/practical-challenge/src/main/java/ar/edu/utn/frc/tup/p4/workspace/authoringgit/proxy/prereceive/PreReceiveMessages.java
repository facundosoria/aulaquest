package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticSeverity;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns a validation report into the lines the teacher reads in the terminal. It uses only what a report holds: the
 * code, the branch, the path, the fixed message and the hint, never the content of a file. Every value is cleaned
 * because the paths come from the push, and the whole text is bounded.
 */
@SuppressWarnings("PMD.CommentSize")
public final class PreReceiveMessages {

    /** Most lines shown, the header and the closing line included. */
    static final int MAX_LINES = 30;

    /** Longest value kept from a path, a message or a hint. */
    private static final int MAX_VALUE = 200;

    /** Closing line of a refused push. */
    private static final String CLOSING = "Fix and push again. Nothing was uploaded to the repository.";

    private PreReceiveMessages() {
    }

    /** How the lines are worded. */
    public enum Style {

        /** The push is refused because of the report. */
        REFUSED,

        /** The push goes on and the report is shown. */
        NOTICE,

        /** The mode only observes: the push goes on whatever the report says. */
        SHADOW
    }

    /**
     * Writes the lines of a report.
     * @param report the validation report
     * @param style how the lines are worded
     * @return the lines, at most {@link #MAX_LINES}; empty when there is no error and no warning to show
     */
    public static List<String> of(TemplateValidationReport report, Style style) {
        boolean enforced = style == Style.REFUSED;
        List<TemplateDiagnostic> shown = report.diagnostics().stream()
                .filter(diagnostic -> diagnostic.severity() != DiagnosticSeverity.INFO).toList();
        if (shown.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        lines.add(header(report, style));
        int room = MAX_LINES - lines.size() - (enforced ? 1 : 0);
        boolean cut = shown.size() > room;
        int listed = cut ? room - 1 : shown.size();
        for (int index = 0; index < listed; index++) {
            lines.add(line(shown.get(index)));
        }
        if (cut) {
            lines.add("  +" + (shown.size() - listed) + " more");
        }
        if (enforced) {
            lines.add(CLOSING);
        }
        return List.copyOf(lines);
    }

    /**
     * Writes the lines of a refusal that has no report, such as a pack over the limits.
     * @param reason the fixed reason
     * @return the lines
     */
    public static List<String> refusal(String reason) {
        return List.of("Template validation failed (1 error)", "  " + clean(reason), CLOSING);
    }

    /**
     * Writes the lines that tell the teacher the validation could not run.
     * @param reason the fixed reason
     * @return the lines
     */
    public static List<String> unavailable(String reason) {
        return List.of("Template validation unavailable: " + clean(reason),
                "Nothing was uploaded to the repository. Retry in a few seconds.");
    }

    private static String header(TemplateValidationReport report, Style style) {
        String counts = plural(report.errorCount(), "error") + ", " + plural(report.warningCount(), "warning");
        return switch (style) {
            case REFUSED -> "Template validation failed (" + counts + ")";
            case NOTICE -> "Template validation: " + counts;
            case SHADOW -> "Template validation (shadow, not enforced): " + counts;
        };
    }

    private static String plural(int count, String noun) {
        return count + " " + noun + (count == 1 ? "" : "s");
    }

    private static String line(TemplateDiagnostic diagnostic) {
        StringBuilder text = new StringBuilder("  ").append(clean(diagnostic.code())).append(' ')
                .append(diagnostic.branch() == null ? "-" : clean(diagnostic.branch()));
        if (diagnostic.path() != null) {
            text.append(' ').append(clean(diagnostic.path()));
        }
        text.append(": ").append(clean(diagnostic.message()));
        if (diagnostic.hint() != null && !diagnostic.hint().isBlank()) {
            text.append(" -> ").append(clean(diagnostic.hint()));
        }
        return text.toString();
    }

    /**
     * Keeps a value on one line, without control characters, and bounds its length.
     * @param value the text
     * @return the cleaned text
     */
    static String clean(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        value.codePoints().limit(MAX_VALUE).forEach(point -> out.appendCodePoint(
                Character.isISOControl(point) || point == ' ' || point == ' ' ? '?' : point));
        return out.toString();
    }
}

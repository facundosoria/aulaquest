package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One piece of feedback for the student, in a shape that is safe to show:
 * it only carries what the student's own code did (file, method, line,
 * category) and the name of a test case. It never carries an expected value
 * nor any code of the tests, so it can be persisted and sent to the front
 * as it is.
 *
 * @param source where the item comes from
 * @param category stable code of the kind of finding, for the front to group or icon by
 * @param severity how much it weighs in the reading order
 * @param dimension the evaluation dimension it explains, if any
 * @param file file of the student's code it points at, if any
 * @param method method it points at, if any
 * @param line line it points at, if any
 * @param column column it points at, if any (compiler diagnostics only)
 * @param caseName display name of the test case, if the item is about one
 * @param message the explanation, in Spanish, addressed to the student
 * @param messageArgs the optional safe untranslated arguments
 * @param messageKey the optional stable translation key
 */
@SuppressWarnings("PMD.CommentSize")
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record FeedbackItem(FeedbackSource source, String category, FeedbackSeverity severity,
        DimensionType dimension, String file, String method, Integer line, Integer column,
        @JsonProperty("case_name") @JsonAlias("caseName") String caseName,
        String message,
        @JsonProperty("message_key") String messageKey,
        @JsonProperty("message_args") java.util.List<Object> messageArgs) {

    /** Validates immutable message arguments on construction. */
    @SuppressWarnings("PMD.UnusedAssignment")
    public FeedbackItem {
        if (messageArgs != null) {
            messageArgs = java.util.List.copyOf(messageArgs);
        }
    }

    /**
     * Adds a stable translation key and safe arguments to this immutable finding.
     * @param key the stable translation key
     * @param arguments the safe untranslated message arguments
     * @return the authorized read result
     */
    public FeedbackItem withMessage(String key, Object... arguments) {
        return new FeedbackItem(source, category, severity, dimension, file, method, line, column, caseName,
                message, key, java.util.List.copyOf(java.util.Arrays.asList(arguments)));
    }

    /**
     * Stable code of the finding, derived on read from {@code message_key} and its arguments.
     * It is never stored, so rows saved before the code existed also expose it.
     * @return the code, or {@code null} when the item has no mapped message key
     */
    @JsonProperty("code")
    public String code() {
        return FeedbackCodes.resolve(messageKey, messageArgs).map(FeedbackCodes.Coded::code).orElse(null);
    }

    /**
     * Named parameters of {@link #code()}, with camelCase keys, derived on read.
     * @return the params, or {@code null} when the item has no code
     */
    @JsonProperty("params")
    public java.util.Map<String, Object> params() {
        return FeedbackCodes.resolve(messageKey, messageArgs).map(FeedbackCodes.Coded::params).orElse(null);
    }

    /**
     * Creates a localized copy without changing semantic evidence.
     * @param text the localized response text
     * @return the authorized read result
     */
    public FeedbackItem localized(String text) {
        return new FeedbackItem(source, category, severity, dimension, file, method, line, column, caseName,
                text, messageKey, messageArgs);
    }

    /**
     * Item that points at a place of the student's code.
     * @param source where the item comes from
     * @param category stable code of the kind of finding
     * @param severity reading weight
     * @param dimension dimension it explains
     * @param location file, method, line and column it points at
     * @param message explanation for the student
     * @return the item
     */
    public static FeedbackItem at(FeedbackSource source, String category, FeedbackSeverity severity,
            DimensionType dimension, CodeLocation location, String message) {
        return new FeedbackItem(source, category, severity, dimension, location.file(), location.method(),
                location.line(), location.column(), null, message, null, null);
    }

    /**
     * Item about a test case, identified only by its name.
     * @param category stable code of the kind of finding
     * @param severity reading weight
     * @param caseName display name of the case
     * @param message explanation for the student
     * @return the item
     */
    public static FeedbackItem forCase(String category, FeedbackSeverity severity, String caseName,
            String message) {
        return new FeedbackItem(FeedbackSource.CASE, category, severity, DimensionType.CORRECTNESS, null, null,
                null, null, caseName, message, null, null);
    }

    /**
     * Item with no location: a status or a summary.
     * @param source where the item comes from
     * @param category stable code of the kind of finding
     * @param severity reading weight
     * @param dimension dimension it explains
     * @param message explanation for the student
     * @return the item
     */
    public static FeedbackItem general(FeedbackSource source, String category, FeedbackSeverity severity,
            DimensionType dimension, String message) {
        return new FeedbackItem(source, category, severity, dimension, null, null, null, null, null, message, null, null);
    }

    /**
     * Place of the student's code an item points at.
     *
     * @param file file name, or {@code null}
     * @param method method name, or {@code null}
     * @param line line number, or {@code null}
     * @param column column number, or {@code null}
     */
    public record CodeLocation(String file, String method, Integer line, Integer column) {
    }
}

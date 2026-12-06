package com.utn.socialnotifications.notifications.templates.validation;

/**
 * One syntax or declaration problem found in a template text (G02-T03).
 *
 * @param field which text failed: {@code title} or {@code body}.
 * @param position zero-based character offset where the problem starts.
 * @param code stable machine-readable code (see the constants of this record).
 * @param message human-readable explanation, in English, for the admin API.
 */
public record TemplateValidationError(String field, int position, String code, String message) {

    /** Field name for the title template. */
    public static final String FIELD_TITLE = "title";

    /** Field name for the body template. */
    public static final String FIELD_BODY = "body";

    /** Field name for the declared variables of a template. */
    public static final String FIELD_VARIABLE = "variables";

    /** A <code>{{</code> was opened and the text ended before <code>}}</code> (BR-01). */
    public static final String UNCLOSED_PLACEHOLDER = "UNCLOSED_PLACEHOLDER";

    /** A <code>}}</code> appeared without a matching <code>{{</code> (BR-01). */
    public static final String UNEXPECTED_CLOSE = "UNEXPECTED_CLOSE";

    /** A <code>{{</code> appeared inside an open placeholder. */
    public static final String NESTED_PLACEHOLDER = "NESTED_PLACEHOLDER";

    /** The placeholder has no variable name, e.g. {@code {{ }}}. */
    public static final String EMPTY_VARIABLE = "EMPTY_VARIABLE";

    /** The variable name is not snake_case. */
    public static final String INVALID_VARIABLE_NAME = "INVALID_VARIABLE_NAME";

    /** Used in the text but not declared as required or fallback (BR-02). */
    public static final String UNDECLARED_VARIABLE = "UNDECLARED_VARIABLE";

    /** Variable name matches a forbidden term associated with sensitive data (G02-T09). */
    public static final String PROHIBITED_VARIABLE_NAME = "PROHIBITED_VARIABLE_NAME";
}

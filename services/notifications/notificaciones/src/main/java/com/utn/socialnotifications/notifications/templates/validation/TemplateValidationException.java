package com.utn.socialnotifications.notifications.templates.validation;

import java.io.Serial;

/**
 * Thrown by the admin flows (G02-T07) when a template fails validation.
 * Carries the full {@link TemplateValidationResult} so the HTTP layer can list
 * every error with its position instead of a generic message.
 */
public class TemplateValidationException extends RuntimeException {

    /** Serialization version. */
    @Serial
    private static final long serialVersionUID = 1L;

    /** Validation outcome that caused this exception. */
    private final transient TemplateValidationResult result;

    /**
     * Creates the exception from a failed validation.
     *
     * @param validationResult outcome with at least one error.
     */
    public TemplateValidationException(final TemplateValidationResult validationResult) {
        super(summarize(validationResult));
        this.result = validationResult;
    }

    /**
     * Returns the validation outcome.
     *
     * @return errors, warnings and referenced variables.
     */
    public TemplateValidationResult getResult() {
        return result;
    }

    /**
     * Builds a one-line message from the first error, for logs.
     *
     * @param validationResult outcome to summarize.
     * @return message.
     */
    private static String summarize(final TemplateValidationResult validationResult) {
        if (validationResult.errors().isEmpty()) {
            return "Template validation failed";
        }
        TemplateValidationError first = validationResult.errors().get(0);
        return "Template validation failed: " + first.code() + " in " + first.field()
                + " at position " + first.position() + " (" + validationResult.errors().size() + " error(s))";
    }
}

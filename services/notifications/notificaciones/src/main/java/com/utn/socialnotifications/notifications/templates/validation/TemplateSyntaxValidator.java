package com.utn.socialnotifications.notifications.templates.validation;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Validates a template as text before it is persisted (G02-T03): balanced {@code {{ }}}
 * delimiters, snake_case variable names, no nesting, and every referenced variable declared
 * either as required or with a fallback (BR-01, BR-02). Variables declared but unused only
 * produce a warning (BR-03).
 *
 * <p>Stateless and framework-free apart from the Spring stereotype, so it can be called from
 * the admin API (G02-T07), the renderer (G02-T04, through {@link #extractVariables}) and tests.
 * It is not invoked by the domain constructor: the blocking point is create/edit.</p>
 */
@Component
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class TemplateSyntaxValidator {

    /** Opening delimiter of a placeholder. */
    private static final String OPEN = "{{";

    /** Closing delimiter of a placeholder. */
    private static final String CLOSE = "}}";

    /** Terms that must not appear in a variable name: sensitive data or credentials (G02-T09). */
    private static final List<String> PROHIBITED_TERMS = List.of("password", "token", "secret", "api_key");

    /** Prefix used when reporting a problem about a variable name. */
    private static final String VARIABLE_PREFIX = "Variable '";

    /**
     * Validates a domain template against its own declarations.
     *
     * @param template template to check.
     * @return errors, warnings and referenced variables.
     */
    public TemplateValidationResult validate(final NotificationTemplate template) {
        return validate(template.getTitleTemplate(), template.getBodyTemplate(),
                template.getRequiredVariables(), template.getFallbackValues());
    }

    /**
     * Validates title and body texts against the declared variables.
     *
     * @param titleTemplate title text with placeholders; null is treated as empty.
     * @param bodyTemplate body text with placeholders; null is treated as empty.
     * @param requiredVariables variables the payload must supply; null means none.
     * @param fallbackValues variables with a fallback value; null means none.
     * @return errors, warnings and referenced variables.
     */
    public TemplateValidationResult validate(final String titleTemplate, final String bodyTemplate,
                                             final Collection<String> requiredVariables,
                                             final Map<String, String> fallbackValues) {
        List<TemplateValidationError> errors = new ArrayList<>();
        List<Reference> references = new ArrayList<>();
        scan(TemplateValidationError.FIELD_TITLE, titleTemplate, errors, references);
        scan(TemplateValidationError.FIELD_BODY, bodyTemplate, errors, references);

        Set<String> declared = new LinkedHashSet<>();
        if (requiredVariables != null) {
            declared.addAll(requiredVariables);
        }
        if (fallbackValues != null) {
            declared.addAll(fallbackValues.keySet());
        }
        for (String variable : declared) {
            if (isProhibited(variable)) {
                errors.add(new TemplateValidationError(TemplateValidationError.FIELD_VARIABLE, 0,
                        TemplateValidationError.PROHIBITED_VARIABLE_NAME,
                        VARIABLE_PREFIX + variable + "' matches a forbidden term associated with sensitive data"));
            }
        }

        Set<String> referenced = new LinkedHashSet<>();
        for (Reference reference : references) {
            if (referenced.add(reference.name()) && !declared.contains(reference.name())) {
                errors.add(new TemplateValidationError(reference.field(), reference.position(),
                        TemplateValidationError.UNDECLARED_VARIABLE,
                        VARIABLE_PREFIX + reference.name() + "' is used but not declared as required or fallback"));
            }
        }

        List<String> warnings = new ArrayList<>();
        for (String variable : declared) {
            if (!referenced.contains(variable)) {
                warnings.add(VARIABLE_PREFIX + variable + "' is declared but never used in the title or body");
            }
        }
        return new TemplateValidationResult(errors, warnings, referenced);
    }

    /**
     * Extracts the variable names referenced in a text, ignoring syntax errors. Meant for the
     * renderer (G02-T04), which works on templates that were already validated on registration.
     *
     * @param text text with placeholders; null is treated as empty.
     * @return variable names in order of first appearance, deduplicated.
     */
    public Set<String> extractVariables(final String text) {
        List<Reference> references = new ArrayList<>();
        scan(TemplateValidationError.FIELD_BODY, text, new ArrayList<>(), references);
        Set<String> names = new LinkedHashSet<>();
        for (Reference reference : references) {
            names.add(reference.name());
        }
        return Collections.unmodifiableSet(names);
    }

    /**
     * Indicates whether a variable name matches a forbidden term (case-insensitive, as a
     * substring so names like {@code access_token} are also rejected).
     *
     * @param variableName declared variable name.
     * @return true when the name contains a forbidden term.
     */
    private static boolean isProhibited(final String variableName) {
        String normalized = variableName.toLowerCase(Locale.ROOT);
        return PROHIBITED_TERMS.stream().anyMatch(normalized::contains);
    }

    /**
     * Walks one text once, collecting placeholder errors and valid references.
     *
     * @param field field being scanned, for error reporting.
     * @param text text to scan; null is treated as empty.
     * @param errors sink for errors found.
     * @param references sink for valid variable references found.
     */
    private static void scan(final String field, final String text, final List<TemplateValidationError> errors,
                             final List<Reference> references) {
        if (text != null) {
            new FieldScanner(field, text, errors, references).run();
        }
    }

    /**
     * A valid variable reference found while scanning.
     *
     * @param name variable name.
     * @param field field where it appeared.
     * @param position offset of its opening delimiter.
     */
    private record Reference(String name, String field, int position) {
    }

    /**
     * Single pass over one text. Keeps the cursor state so each step stays small.
     */
    private static final class FieldScanner {

        /** Field being scanned, for error reporting. */
        private final String field;

        /** Text being scanned. */
        private final String text;

        /** Sink for errors found. */
        private final List<TemplateValidationError> errors;

        /** Sink for valid references found. */
        private final List<Reference> references;

        /** Offset of the currently open placeholder, or -1 when none is open. */
        private int openAt = -1;

        /** True when a nested opening was found inside the current placeholder. */
        private boolean nested;

        /**
         * Creates a scanner for one text.
         *
         * @param fieldName field being scanned.
         * @param content text to scan.
         * @param errorSink sink for errors.
         * @param referenceSink sink for references.
         */
        FieldScanner(final String fieldName, final String content, final List<TemplateValidationError> errorSink,
                     final List<Reference> referenceSink) {
            this.field = fieldName;
            this.text = content;
            this.errors = errorSink;
            this.references = referenceSink;
        }

        /** Runs the pass over the whole text. */
        void run() {
            int index = 0;
            while (index < text.length()) {
                if (text.startsWith(OPEN, index)) {
                    onOpen(index);
                    index += OPEN.length();
                } else if (text.startsWith(CLOSE, index)) {
                    onClose(index);
                    index += CLOSE.length();
                } else {
                    index++;
                }
            }
            if (openAt >= 0) {
                addError(openAt, TemplateValidationError.UNCLOSED_PLACEHOLDER,
                        "Placeholder opened with '{{' is never closed");
            }
        }

        /**
         * Handles an opening delimiter.
         *
         * @param index offset of the delimiter.
         */
        private void onOpen(final int index) {
            if (openAt >= 0) {
                addError(index, TemplateValidationError.NESTED_PLACEHOLDER,
                        "Placeholder opened inside another placeholder");
                nested = true;
            } else {
                openAt = index;
            }
        }

        /**
         * Handles a closing delimiter: validates the enclosed name unless the placeholder was
         * already reported as nested.
         *
         * @param index offset of the delimiter.
         */
        private void onClose(final int index) {
            if (openAt < 0) {
                addError(index, TemplateValidationError.UNEXPECTED_CLOSE,
                        "Closing '}}' without a matching '{{'");
            } else if (!nested) {
                acceptName(text.substring(openAt + OPEN.length(), index));
            }
            openAt = -1;
            nested = false;
        }

        /**
         * Validates the name inside a closed placeholder and records it as a reference.
         *
         * @param rawName text between the delimiters.
         */
        private void acceptName(final String rawName) {
            String name = rawName.trim();
            if (name.isEmpty()) {
                addError(openAt, TemplateValidationError.EMPTY_VARIABLE, "Placeholder has no variable name");
            } else if (!NotificationTemplate.VARIABLE_NAME_PATTERN.matcher(name).matches()) {
                addError(openAt, TemplateValidationError.INVALID_VARIABLE_NAME,
                        VARIABLE_PREFIX + name + "' must be snake_case (lowercase letters, digits and underscores)");
            } else {
                references.add(new Reference(name, field, openAt));
            }
        }

        /**
         * Records an error for this field.
         *
         * @param position offset of the problem.
         * @param code error code.
         * @param message explanation.
         */
        private void addError(final int position, final String code, final String message) {
            errors.add(new TemplateValidationError(field, position, code, message));
        }
    }
}

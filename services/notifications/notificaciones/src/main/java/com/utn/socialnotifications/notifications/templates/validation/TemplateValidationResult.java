package com.utn.socialnotifications.notifications.templates.validation;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Outcome of validating a template against its declared variables (G02-T03).
 *
 * @param errors problems that block the template; empty when valid.
 * @param warnings non-blocking notices, e.g. declared but unused variables.
 * @param referencedVariables variable names found in the texts, deduplicated.
 */
public record TemplateValidationResult(List<TemplateValidationError> errors, List<String> warnings,
                                       Set<String> referencedVariables) {

    /**
     * Defensive, order-preserving copies so callers cannot mutate the result.
     *
     * @param errors problems that block the template.
     * @param warnings non-blocking notices.
     * @param referencedVariables variables found in the texts, in order of appearance.
     */
    public TemplateValidationResult {
        errors = List.copyOf(errors);
        warnings = List.copyOf(warnings);
        referencedVariables = Collections.unmodifiableSet(new LinkedHashSet<>(referencedVariables));
    }

    /**
     * Indicates whether the template can be persisted.
     *
     * @return true when there are no errors; warnings do not count.
     */
    public boolean isValid() {
        return errors.isEmpty();
    }
}

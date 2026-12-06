package com.utn.socialnotifications.notifications.triggercatalog.template;

/**
 * Validates that a referenced notification template is usable.
 *
 * <p>Port consumed by the trigger catalog service; the JDBC-backed adapter is
 * provided on a later slice.
 */
public interface TemplateReferenceValidator {

    /**
     * Checks the current availability of the given template identifier.
     *
     * @param templateId template identifier to validate.
     * @return availability status of the template.
     */
    TemplateReferenceStatus check(String templateId);
}

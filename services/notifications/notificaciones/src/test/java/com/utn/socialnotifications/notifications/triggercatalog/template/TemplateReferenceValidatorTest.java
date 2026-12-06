package com.utn.socialnotifications.notifications.triggercatalog.template;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TemplateReferenceValidatorTest {

    private final TemplateReferenceValidator validator = templateId -> "TPL_APROBADA".equals(templateId)
            ? TemplateReferenceStatus.AVAILABLE
            : TemplateReferenceStatus.NOT_FOUND;

    @Test
    void onlyAvailableStatusMapsToUsableTemplate() {
        assertTrue(validator.check("TPL_APROBADA").isAvailable());
    }

    @Test
    void missingTemplateFailsClosed() {
        assertFalse(validator.check("TPL_DESCONOCIDA").isAvailable());
    }

    @Test
    void draftOnlyAndDeprecatedTemplatesFailClosed() {
        assertFalse(TemplateReferenceStatus.NOT_APPROVED.isAvailable());
        assertFalse(TemplateReferenceStatus.NOT_ACTIVE.isAvailable());
    }
}

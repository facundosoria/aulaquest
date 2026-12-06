package com.utn.socialnotifications.notifications.templates.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TemplateStatusTest {

    @Test
    void shouldAllowOnlyTheDefinedTransitions() {
        assertTrue(TemplateStatus.BORRADOR.canTransitionTo(TemplateStatus.APROBADA));
        assertFalse(TemplateStatus.BORRADOR.canTransitionTo(TemplateStatus.DEPRECADA));
        assertFalse(TemplateStatus.BORRADOR.canTransitionTo(TemplateStatus.BORRADOR));

        assertTrue(TemplateStatus.APROBADA.canTransitionTo(TemplateStatus.DEPRECADA));
        assertFalse(TemplateStatus.APROBADA.canTransitionTo(TemplateStatus.BORRADOR));
        assertFalse(TemplateStatus.APROBADA.canTransitionTo(TemplateStatus.APROBADA));

        assertFalse(TemplateStatus.DEPRECADA.canTransitionTo(TemplateStatus.BORRADOR));
        assertFalse(TemplateStatus.DEPRECADA.canTransitionTo(TemplateStatus.APROBADA));
        assertFalse(TemplateStatus.DEPRECADA.canTransitionTo(TemplateStatus.DEPRECADA));
    }
}

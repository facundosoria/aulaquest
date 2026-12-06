package com.utn.socialnotifications.notifications.triggercatalog.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TriggerSpecsTest {

    @Test
    void acceptsUppercaseUnderscoreTriggerIds() {
        assertTrue(TriggerSpecs.isValidTriggerId("NUEVO_DESAFIO_PUBLICADO"));
    }

    @Test
    void patternConstantMatchesApprovedTriggerId() {
        assertTrue("NUEVO_DESAFIO_PUBLICADO".matches(TriggerSpecs.TRIGGER_ID_PATTERN));
    }

    @Test
    void rejectsLowercaseTriggerIds() {
        assertFalse(TriggerSpecs.isValidTriggerId("nuevo_desafio"));
    }

    @Test
    void rejectsHyphenatedTriggerIds() {
        assertFalse(TriggerSpecs.isValidTriggerId("NUEVO-DESAFIO"));
    }

    @Test
    void rejectsBlankAndNullTriggerIds() {
        assertFalse(TriggerSpecs.isValidTriggerId(""));
        assertFalse(TriggerSpecs.isValidTriggerId(null));
    }
}
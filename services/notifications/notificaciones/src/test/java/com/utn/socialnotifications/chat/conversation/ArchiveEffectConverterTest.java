package com.utn.socialnotifications.chat.conversation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ArchiveEffectConverterTest {

    @Test
    void readsTheRetiredPurgeEffectAsRetainedUnderRegime() {
        assertEquals(ArchiveEffect.RETAIN_UNDER_REGIME,
                ArchiveEffectConverter.convertToEntityAttribute("PURGE_SOCIAL"));
    }

    @Test
    void roundTripsEveryCurrentEffectByName() {
        for (ArchiveEffect effect : ArchiveEffect.values()) {
            String stored = ArchiveEffectConverter.convertToDatabaseColumn(effect);
            assertEquals(effect.name(), stored);
            assertEquals(effect, ArchiveEffectConverter.convertToEntityAttribute(stored));
        }
    }

    @Test
    void keepsNullAsNullAndRejectsUnknownValues() {
        assertNull(ArchiveEffectConverter.convertToDatabaseColumn(null));
        assertNull(ArchiveEffectConverter.convertToEntityAttribute(null));
        assertThrows(IllegalArgumentException.class,
                () -> ArchiveEffectConverter.convertToEntityAttribute("SOMETHING_ELSE"));
    }
}

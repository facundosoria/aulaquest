package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NameKeysTest {

    @Test
    void ignoresCaseAccentsAndSeparators() {
        assertEquals("ingles-2024", NameKeys.normalize("Inglés 2024"));
        assertEquals("ingles-2024", NameKeys.normalize("INGLES-2024"));
        assertEquals("ingles-2024", NameKeys.normalize("ingles_2024"));
        assertEquals("ingles-2024", NameKeys.normalize("  Ingles -- 2024 - "));
    }

    @Test
    void keepsDifferentNamesApart() {
        assertNotEquals(NameKeys.normalize("INGLES-2024"), NameKeys.normalize("INGLES-2024-1W1"));
        assertNotEquals(NameKeys.normalize("INGLES-2024"), NameKeys.normalize("INGLES2024"));
    }

    @Test
    void returnsNullForNamesWithoutContent() {
        assertNull(NameKeys.normalize(null));
        assertNull(NameKeys.normalize("   "));
        assertNull(NameKeys.normalize(" - _ "));
    }
}

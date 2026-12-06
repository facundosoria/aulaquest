package ar.edu.utn.frc.tup.p4.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests of the resolution of a language from the name a stored row holds.
 */
class ProgrammingLanguageTest {

    @Test
    void resolvesAnExactStoredName() {
        assertEquals(java.util.Optional.of(ProgrammingLanguage.JAVA),
                ProgrammingLanguage.fromStoredName("JAVA"));
    }

    @Test
    void ignoresTheCaseAndTheSurroundingBlanksOfTheStoredName() {
        assertEquals(java.util.Optional.of(ProgrammingLanguage.JAVA),
                ProgrammingLanguage.fromStoredName("  java "));
    }

    @Test
    void doesNotResolveANameNoLanguageCarries() {
        assertTrue(ProgrammingLanguage.fromStoredName("KOTLIN").isEmpty());
        assertTrue(ProgrammingLanguage.fromStoredName("JAVA-1234").isEmpty());
    }

    @Test
    void doesNotResolveWithoutAName() {
        assertTrue(ProgrammingLanguage.fromStoredName(null).isEmpty());
        assertTrue(ProgrammingLanguage.fromStoredName("   ").isEmpty());
    }
}

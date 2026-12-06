package ar.edu.utn.frc.tup.p4.services.courseCohort;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvitationCodesTest {

    @Test
    void normalizeTrimsAndUpperCases() {
        assertEquals("AB-1", InvitationCodes.normalize("  ab-1 "));
        assertEquals("MI_CODIGO", InvitationCodes.normalize("Mi_Codigo"));
    }

    @Test
    void normalizeKeepsNull() {
        assertNull(InvitationCodes.normalize(null));
    }

    @Test
    void normalizeIgnoresTheDefaultLocale() {
        Locale previous = Locale.getDefault();
        try {
            // En turco "i".toUpperCase() da "İ"; con Locale.ROOT debe quedar "I".
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals("PIV", InvitationCodes.normalize("piv"));
        } finally {
            Locale.setDefault(previous);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "piv-2026", "MI_CODIGO", " padded ", "0123456789"})
    void acceptsLettersDigitsHyphenAndUnderscore(String code) {
        assertTrue(InvitationCodes.isValidCustomCode(code));
    }

    @Test
    void acceptsExactlyTwentyCharacters() {
        assertTrue(InvitationCodes.isValidCustomCode("x".repeat(20)));
        assertFalse(InvitationCodes.isValidCustomCode("x".repeat(21)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "MI CODIGO", "A&B", "A%20B", "A+B", "ñandu", "A​B", "pıv"})
    void rejectsAnythingElse(String code) {
        assertFalse(InvitationCodes.isValidCustomCode(code));
    }

    @Test
    void rejectsNull() {
        assertFalse(InvitationCodes.isValidCustomCode(null));
    }
}

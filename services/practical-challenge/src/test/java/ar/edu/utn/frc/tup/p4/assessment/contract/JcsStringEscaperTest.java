package ar.edu.utn.frc.tup.p4.assessment.contract;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** RFC 8785 string escaping and surrogate validation of the canonical form. */
class JcsStringEscaperTest {

    @Test
    void escapesTheMandatorySingleCharacters() {
        assertEquals("\"\\\"\"", escaped("\""));
        assertEquals("\"\\\\\"", escaped("\\"));
        assertEquals("\"\\b\"", escaped("\b"));
        assertEquals("\"\\t\"", escaped("\t"));
        assertEquals("\"\\n\"", escaped("\n"));
        assertEquals("\"\\f\"", escaped("\f"));
        assertEquals("\"\\r\"", escaped("\r"));
    }

    @Test
    void escapesControlCharactersAsFourDigitUnicode() {
        assertEquals("\"\\u0000\"", escaped("\u0000"));
        assertEquals("\"\\u001f\"", escaped("\u001f"));
    }

    @Test
    void leavesOrdinaryCharactersUnescaped() {
        assertEquals("\"ñ /?\"", escaped("ñ /?"));
    }

    @Test
    void preservesAValidSurrogatePair() {
        String emoji = "\uD83D\uDE00";

        assertEquals("\"" + emoji + "\"", escaped(emoji));
    }

    @Test
    void rejectsAnUnpairedLowSurrogate() {
        assertThrows(IllegalArgumentException.class, () -> escaped("\uDE00"));
    }

    @Test
    void rejectsAnUnpairedHighSurrogate() {
        assertThrows(IllegalArgumentException.class, () -> escaped("\uD83D"));
        assertThrows(IllegalArgumentException.class, () -> escaped("\uD83Dx"));
    }

    private String escaped(String value) {
        StringBuilder output = new StringBuilder();
        JcsStringEscaper.append(value, output);
        return output.toString();
    }
}

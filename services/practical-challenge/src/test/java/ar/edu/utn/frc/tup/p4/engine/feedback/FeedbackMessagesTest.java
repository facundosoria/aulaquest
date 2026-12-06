package ar.edu.utn.frc.tup.p4.engine.feedback;

import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.MissingResourceException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FeedbackMessagesTest {

    private final FeedbackMessages messages = FeedbackMessages.forStudent();

    @Test
    void theStudentReadsSpanishFromTheBundle() {
        assertEquals("¡Pasaste los 4 casos de prueba!", messages.get("feedback.allCasesPassed", 4));
        assertEquals("No pasó el caso «caso: lista vacía».", messages.get("feedback.case.failed", "caso: lista vacía"));
    }

    @Test
    void aCountOfOneReadsTheSingularVariant() {
        assertEquals("¡Pasaste el caso de prueba!", messages.get("feedback.allCasesPassed", 1));
        assertEquals("¡Pasaste el caso de prueba!", messages.get("feedback.allCasesPassed", 1L));
        assertEquals("¡Pasaste el caso de prueba!", messages.get("feedback.allCasesPassed", "1"));
        assertEquals("Y otro caso más no pasó.", messages.get("feedback.case.moreFailed", 1));
        assertEquals("Arreglaste el bug: ahora pasa el test que fallaba con el código original.",
                messages.get("feedback.bugFix.fixed", 1));
        assertEquals("Todavía no arreglaste el bug: el test que fallaba con el código original sigue fallando.",
                messages.get("feedback.bugFix.notFixed", 1, 0));
        assertEquals("Un test que pasaba con el código original ahora falla; revisá que el arreglo no rompa lo "
                + "que ya funcionaba.", messages.get("feedback.bugFix.regressions", 1));
    }

    @Test
    void anotherCountOrAKeyWithoutVariantKeepsTheTextAsItIs() {
        assertEquals("Arreglaste el bug: ahora pasan los 2 tests que fallaban con el código original.",
                messages.get("feedback.bugFix.fixed", 2));
        assertEquals("Y 2 casos más no pasaron.", messages.get("feedback.case.moreFailed", 2));
        assertEquals("No pasó el caso «1».", messages.get("feedback.case.failed", "1"));
    }

    @Test
    void theEnglishBundleHasTheSameSingularVariants() {
        FeedbackMessages english = new FeedbackMessages(Locale.ENGLISH);

        assertEquals("You fixed the bug: the test that failed with the original code passes now.",
                english.get("feedback.bugFix.fixed", 1));
        assertEquals("The observed test case passed.", english.get("feedback.allCasesPassed", 1));
    }

    @Test
    void aStoredFindingIsLocalizedInTheSingularToo() {
        assertEquals("Un test que pasaba con el código original ahora falla; revisá que el arreglo no rompa lo "
                + "que ya funcionaba.", messages.getIfComplete("feedback.bugFix.regressions", 1).orElseThrow());
    }

    @Test
    void aPlaceholderIsReplacedOnceEvenIfTheValueLooksLikeAnotherOne() {
        assertEquals("el texto \"{1}\" aparece 3 veces; guardalo en una constante.",
                messages.get("static.duplicateLiteral", "{1}", 3));
    }

    @Test
    void quotesNeedNoEscaping() {
        assertEquals("falta un punto y coma ';'", messages.get("compile.semicolonExpected"));
    }

    @Test
    void anUnknownKeyIsAProgrammingError() {
        assertThrows(MissingResourceException.class, () -> messages.get("no.such.key"));
    }

    @Test
    void aLanguageWithoutBundleIsRejected() {
        assertThrows(MissingResourceException.class, () -> new FeedbackMessages(Locale.forLanguageTag("xx")));
    }
}

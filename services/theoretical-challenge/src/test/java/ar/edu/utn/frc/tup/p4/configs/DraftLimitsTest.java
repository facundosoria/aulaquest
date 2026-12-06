package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** HU47, HU61: validar límites del autoguardado, incluidos sus extremos. */
class DraftLimitsTest {
    @ParameterizedTest
    @CsvSource({"0,10", "-1,10", "1,0", "1,-1", "0,0"})
    @DisplayName("HU47 HU61: ambos límites deben ser positivos")
    void rejectsNonPositiveLimits(final int response, final int draft) {
        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new DraftLimits(response, draft));
        assertEquals("app.drafts.max-response-chars y app.drafts.max-draft-chars tienen que ser positivos",
                failure.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"2,1", "101,100"})
    @DisplayName("HU47 HU61: una respuesta no puede superar al borrador completo")
    void rejectsResponseLargerThanDraft(final int response, final int draft) {
        final IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new DraftLimits(response, draft));
        assertEquals("app.drafts.max-response-chars no puede superar a app.drafts.max-draft-chars", failure.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"1,1", "1,2", "100,1000"})
    @DisplayName("HU47 HU61: aceptar límites positivos incluso cuando son iguales")
    void acceptsValidLimits(final int response, final int draft) {
        final DraftLimits limits = new DraftLimits(response, draft);
        assertEquals(response, limits.maxResponseChars());
        assertEquals(draft, limits.maxDraftChars());
    }
}

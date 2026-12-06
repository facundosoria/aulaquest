package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * HU91-CA6 (#10479): la clave de idempotencia del pedido de sugerencia es un UUID v5 del
 * {@code evaluation_item_id}. Los valores esperados salen de {@code uuid.uuid5} de Python, una
 * implementacion de referencia independiente de la nuestra.
 */
class SuggestionIdempotencyKeyTest {

    @Test
    @DisplayName("HU91-CA6: la clave coincide con un UUID v5 de referencia")
    void matchesAReferenceUuidV5() {
        assertEquals(UUID.fromString("8eab8311-5f1e-5cf8-bf48-ca9364f8be1d"), SuggestionIdempotencyKey.of(42));
        assertEquals(UUID.fromString("a1255e12-67a6-5d4b-bd8f-b32c891bf041"), SuggestionIdempotencyKey.of(43));
    }

    @Test
    @DisplayName("HU91-CA6: la misma respuesta da siempre la misma clave, y otra respuesta otra")
    void theSameAnswerAlwaysGivesTheSameKey() {
        assertEquals(SuggestionIdempotencyKey.of(42), SuggestionIdempotencyKey.of(42));
        assertNotEquals(SuggestionIdempotencyKey.of(42), SuggestionIdempotencyKey.of(43));
    }

    @Test
    @DisplayName("HU91-CA6: la clave es un UUID version 5 con la variante del RFC")
    void isAVersion5Uuid() {
        final UUID key = SuggestionIdempotencyKey.of(7);

        assertEquals(5, key.version());
        assertEquals(2, key.variant());
    }

    @Test
    @DisplayName("Re-analisis: cada re-analisis tiene su clave, un UUID v5 de evaluation_item:{id}:reanalysis:{n}")
    void eachReanalysisHasItsOwnKey() {
        assertEquals(UUID.fromString("55590707-590d-5d13-93f0-eafdd93b5724"), SuggestionIdempotencyKey.ofReanalysis(42, 1));
        assertEquals(UUID.fromString("426cbd7a-154a-5316-bd34-9e0525aa5208"), SuggestionIdempotencyKey.ofReanalysis(42, 2));
        // La sugerencia original conserva su clave de siempre.
        assertEquals(UUID.fromString("8eab8311-5f1e-5cf8-bf48-ca9364f8be1d"), SuggestionIdempotencyKey.of(42));
        assertNotEquals(SuggestionIdempotencyKey.of(42), SuggestionIdempotencyKey.ofReanalysis(42, 1));
    }

    @Test
    @DisplayName("llm 4.109.0 - en la revision 0 la clave es la de siempre; cada revision nueva da otra")
    void theRevisionOfTheTeacherInputsChangesTheKey() {
        assertEquals(SuggestionIdempotencyKey.of(42), SuggestionIdempotencyKey.of(42, 0));
        assertEquals(SuggestionIdempotencyKey.ofReanalysis(42, 2), SuggestionIdempotencyKey.ofReanalysis(42, 2, 0));
        assertNotEquals(SuggestionIdempotencyKey.of(42), SuggestionIdempotencyKey.of(42, 1));
        assertNotEquals(SuggestionIdempotencyKey.of(42, 1), SuggestionIdempotencyKey.of(42, 2));
        assertNotEquals(SuggestionIdempotencyKey.ofReanalysis(42, 2), SuggestionIdempotencyKey.ofReanalysis(42, 2, 1));
        assertNotEquals(SuggestionIdempotencyKey.of(42, 1), SuggestionIdempotencyKey.ofReanalysis(42, 1, 1));
        assertEquals(SuggestionIdempotencyKey.of(42, 3), SuggestionIdempotencyKey.of(42, 3));
    }
}

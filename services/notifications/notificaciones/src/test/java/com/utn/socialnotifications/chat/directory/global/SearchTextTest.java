package com.utn.socialnotifications.chat.directory.global;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class SearchTextTest {

    @Test
    void removesAccentsCaseAndPunctuation() {
        assertEquals("maria jose pena o neill", SearchText.normalize("  María-José   PEÑA O'Neill "));
    }

    @Test
    void anEmptyOrNullTextNormalizesToEmpty() {
        assertEquals("", SearchText.normalize(null));
        assertEquals("", SearchText.normalize(" ¡¿ "));
    }

    @Test
    void splitsTheTermInDistinctWords() {
        assertEquals(List.of("gomez", "sofia"), SearchText.tokens("Gómez, Sofía gomez"));
        assertEquals(List.of(), SearchText.tokens("   "));
    }

    @Test
    void writesAPostgresArrayLiteral() {
        assertEquals("{gomez,sofia}", SearchText.arrayLiteral(List.of("gomez", "sofia")));
        assertEquals("{}", SearchText.arrayLiteral(List.of()));
    }
}

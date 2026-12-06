package com.utn.socialnotifications.common.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class TextLimiterTest {

    @Test
    void keepsAValueThatIsExactlyTheLimit() {
        String exact = "a".repeat(100);

        assertEquals(exact, TextLimiter.truncate(exact, 100));
    }

    @Test
    void returnsNullWhenTheValueIsNull() {
        assertNull(TextLimiter.truncate(null, 100));
    }

    @Test
    void keepsAnEmptyValue() {
        assertEquals("", TextLimiter.truncate("", 100));
    }

    @Test
    void cutsALongerValueAndEndsWithAnEllipsis() {
        String cut = TextLimiter.truncate("a".repeat(160), 100);

        assertEquals(100, cut.length());
        assertEquals(TextLimiter.ELLIPSIS, cut.substring(cut.length() - 1));
    }
}

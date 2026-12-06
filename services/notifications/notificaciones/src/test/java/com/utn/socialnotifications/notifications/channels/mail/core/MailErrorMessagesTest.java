package com.utn.socialnotifications.notifications.channels.mail.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class MailErrorMessagesTest {

    @Test
    void returnsNullWhenInputIsNull() {
        assertNull(MailErrorMessages.sanitize(null));
    }

    @Test
    void collapsesNewlinesToSpaces() {
        assertEquals("a b c", MailErrorMessages.sanitize("a\r\nb\nc"));
    }

    @Test
    void trimsMessagesLongerThanMaxLength() {
        String raw = repeat('x', 600);
        String sanitized = MailErrorMessages.sanitize(raw);
        assertEquals(512, sanitized.length());
    }

    @Test
    void keepsShortMessagesUntouched() {
        assertEquals("hello world", MailErrorMessages.sanitize("hello world"));
    }

    private static String repeat(final char character, final int times) {
        StringBuilder builder = new StringBuilder(times);
        for (int index = 0; index < times; index++) {
            builder.append(character);
        }
        return builder.toString();
    }
}
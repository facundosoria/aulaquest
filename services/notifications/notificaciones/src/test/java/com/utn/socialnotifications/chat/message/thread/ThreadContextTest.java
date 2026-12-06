package com.utn.socialnotifications.chat.message.thread;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.model.AuthorRole;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ThreadContextTest {

    private static final Instant T0 = Instant.parse("2026-10-04T12:00:00Z");

    @Test
    void anEmptyContextHasNoPositionsAndIsNotAnError() {
        ThreadContext context = ThreadContext.of(List.of(), null);

        assertTrue(context.minusTwo().isEmpty());
        assertTrue(context.minusOne().isEmpty());
        assertTrue(context.plusOne().isEmpty());
        assertTrue(context.isEmpty());
    }

    @Test
    void oneMessageBeforeIsMinusOneAndMinusTwoIsAbsent() {
        ContextMessage only = message("a", 0);

        ThreadContext context = ThreadContext.of(List.of(only), null);

        assertEquals(Optional.of(only), context.minusOne());
        assertTrue(context.minusTwo().isEmpty());
    }

    @Test
    void whenThereAreMoreThanTwoBeforeOnlyTheNearestTwoAreKeptOldestFirst() {
        ContextMessage oldest = message("a", 0);
        ContextMessage second = message("b", 1);
        ContextMessage nearest = message("c", 2);

        ThreadContext context = ThreadContext.of(List.of(oldest, second, nearest), null);

        assertEquals(Optional.of(second), context.minusTwo());
        assertEquals(Optional.of(nearest), context.minusOne());
    }

    @Test
    void theMessageAfterIsOptionalAndWhenPresentIsPlusOne() {
        ContextMessage after = message("z", 5);

        ThreadContext context = ThreadContext.of(List.of(message("a", 0)), after);

        assertEquals(Optional.of(after), context.plusOne());
        assertEquals(false, context.isEmpty());
    }

    private static ContextMessage message(final String content, final int minutes) {
        return new ContextMessage(UUID.randomUUID(), UUID.randomUUID(), AuthorRole.STUDENT, content,
                T0.plusSeconds(minutes * 60L));
    }
}

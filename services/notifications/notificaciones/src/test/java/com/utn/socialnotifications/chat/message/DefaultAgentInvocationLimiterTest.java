package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class DefaultAgentInvocationLimiterTest {

    private static final UUID CHANNEL = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID SENDER = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    @Test
    void allowsInvocationWhenTheFlagIsOn() {
        assertTrue(new DefaultAgentInvocationLimiter(true).allowInvocation(CHANNEL, SENDER));
    }

    @Test
    void treatsAMentionAsAPlainMessageWhenTheFlagIsOff() {
        assertFalse(new DefaultAgentInvocationLimiter(false).allowInvocation(CHANNEL, SENDER));
    }

    @Test
    void theNoArgConstructorKeepsInvocationsOnForTestsWithoutSpring() {
        assertTrue(new DefaultAgentInvocationLimiter().allowInvocation(CHANNEL, SENDER));
    }
}

package com.utn.socialnotifications.chat.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying ChatMessage retention classification and incident flags (HU 5/1 - T01).
 */
class ChatMessageRetentionTest {

    private static final UUID ID = UUID.randomUUID();
    private static final UUID CHANNEL = UUID.randomUUID();
    private static final UUID AUTHOR = UUID.randomUUID();
    private static final Instant NOW = Instant.now();

    @Test
    void defaultRetentionClassIsSocial() {
        ChatMessage message = ChatMessage.builder()
                .id(ID)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.STUDENT)
                .content("hello")
                .createdAt(NOW)
                .build();

        assertEquals(RetentionClass.SOCIAL, message.getRetentionClass());
        assertFalse(message.isRetainedByIncident());
    }

    @Test
    void explicitRetentionClassAcademicIsAssigned() {
        ChatMessage message = ChatMessage.builder()
                .id(ID)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.PROFESSOR)
                .content("academic notice")
                .retentionClass(RetentionClass.ACADEMIC)
                .createdAt(NOW)
                .build();

        assertEquals(RetentionClass.ACADEMIC, message.getRetentionClass());
    }

    @Test
    void explicitRetentionClassAiIsAssigned() {
        ChatMessage message = ChatMessage.builder()
                .id(ID)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.AGENT)
                .content("AI response")
                .retentionClass(RetentionClass.AI)
                .createdAt(NOW)
                .build();

        assertEquals(RetentionClass.AI, message.getRetentionClass());
    }

    @Test
    void builderCarriesTheIncidentHoldOnInsert() {
        ChatMessage message = ChatMessage.builder()
                .id(ID)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.STUDENT)
                .content("reported text")
                .retainedByIncident(true)
                .createdAt(NOW)
                .build();

        assertTrue(message.isRetainedByIncident());
    }
}

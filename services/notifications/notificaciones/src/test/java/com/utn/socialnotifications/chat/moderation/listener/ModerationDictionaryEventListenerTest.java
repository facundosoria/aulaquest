package com.utn.socialnotifications.chat.moderation.listener;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.moderation.service.LexicalFilterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ModerationDictionaryEventListenerTest {

    @Mock
    private LexicalFilterService lexicalFilterService;

    @Mock
    private com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService cacheService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ModerationDictionaryEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new ModerationDictionaryEventListener(lexicalFilterService, cacheService, objectMapper);
    }

    @Test
    @DisplayName("Should trigger dictionary reload when DICTIONARY-UPDATED event is received")
    void shouldReloadDictionaryWhenDictionaryUpdatedEventReceived() {
        String eventJson = """
            {
              "eventId": "550e8400-e29b-41d4-a716-446655440000",
              "event_type": "DICTIONARY-UPDATED",
              "eventVersion": 1,
              "timestamp": "2026-10-04T12:00:00Z",
              "producer": "backoffice",
              "payload": {
                "patternVersion": "v1.0.1",
                "action": "ADDED"
              }
            }
            """;

        listener.onChatEvent(eventJson);

        verify(lexicalFilterService, times(1)).reloadDictionary();
        verify(cacheService, times(1)).invalidateAll();
    }

    @Test
    @DisplayName("Should ignore unrelated event types without reloading dictionary")
    void shouldIgnoreUnrelatedEventTypes() {
        String eventJson = """
            {
              "eventId": "550e8400-e29b-41d4-a716-446655440001",
              "event_type": "MESSAGE-SENT",
              "eventVersion": 1,
              "timestamp": "2026-10-04T12:00:00Z",
              "producer": "chat",
              "payload": {}
            }
            """;

        listener.onChatEvent(eventJson);

        verify(lexicalFilterService, never()).reloadDictionary();
        verify(cacheService, never()).invalidateAll();
    }

    @Test
    @DisplayName("Should handle null or blank payload without exception")
    void shouldHandleNullOrBlankPayload() {
        listener.onChatEvent(null);
        listener.onChatEvent("   ");

        verify(lexicalFilterService, never()).reloadDictionary();
        verify(cacheService, never()).invalidateAll();
    }

    @Test
    @DisplayName("Should handle invalid JSON payload without crashing")
    void shouldHandleInvalidJsonGracefully() {
        listener.onChatEvent("not a valid json");

        verify(lexicalFilterService, never()).reloadDictionary();
        verify(cacheService, never()).invalidateAll();
    }
}

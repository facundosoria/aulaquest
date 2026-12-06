package com.utn.socialnotifications.chat.moderation.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.moderation.model.ModerationOutboxEvent;
import com.utn.socialnotifications.chat.moderation.model.OutboxStatus;
import com.utn.socialnotifications.chat.moderation.repository.ModerationOutboxRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit test suite for {@link ModerationOutboxService} (HU 4/2 / T05).
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU 4/2 / T05 - Moderation Outbox Service Tests")
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals"})
class ModerationOutboxServiceTest {

    @Mock
    private ModerationOutboxRepository outboxRepository;

    private ObjectMapper objectMapper;
    private ModerationOutboxService outboxService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        outboxService = new ModerationOutboxService(outboxRepository, objectMapper);
    }

    @Test
    @DisplayName("Should successfully enqueue MODERATION_DECISION_REVERSED event")
    void shouldEnqueueDecisionReversedSuccessfully() {
        UUID messageId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();

        when(outboxRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        ModerationOutboxEvent result = outboxService.enqueueDecisionReversed(
                messageId, decisionId);

        assertNotNull(result);
        assertEquals(OutboxStatus.PENDING, result.getStatus());
        assertEquals(messageId.toString(), result.getAggregateId());
        assertEquals("ChatMessage", result.getAggregateType());
        assertEquals("MODERATION_DECISION_REVERSED", result.getEventType());

        ArgumentCaptor<ModerationOutboxEvent> captor =
                ArgumentCaptor.forClass(ModerationOutboxEvent.class);
        verify(outboxRepository).save(captor.capture());

        ModerationOutboxEvent saved = captor.getValue();
        assertNotNull(saved.getPayload());
    }

    @Test
    @DisplayName("Should throw IllegalArgumentException when payload serialization fails")
    void shouldThrowExceptionWhenSerializationFails() throws Exception {
        ObjectMapper mockMapper = org.mockito.Mockito.mock(ObjectMapper.class);
        // The service works on its own copy of the mapper with the discovered modules registered.
        when(mockMapper.copy()).thenReturn(mockMapper);
        when(mockMapper.findAndRegisterModules()).thenReturn(mockMapper);
        when(mockMapper.writeValueAsString(any())).thenThrow(
                new JsonProcessingException("Serialization failed") {});

        ModerationOutboxService failingService = new ModerationOutboxService(
                outboxRepository, mockMapper);

        UUID messageId = UUID.randomUUID();
        UUID decisionId = UUID.randomUUID();

        assertThrows(IllegalArgumentException.class, () ->
                failingService.enqueueDecisionReversed(messageId, decisionId));
    }
}

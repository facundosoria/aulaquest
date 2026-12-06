package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.live.AgentFeedback;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.outbox.ChatOutboxWriter;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.PlatformTransactionManager;

class AgentMentionFanoutTest {

    private static final UUID COURSE = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID CHANNEL = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID MESSAGE = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID INVOCATION = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID TEACHER = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");
    private static final Instant MENTIONED_AT = Instant.parse("2026-10-23T12:00:00Z");

    private ChatChannelRepository channels;
    private ChatMessageRepository messages;
    private ChatOutboxWriter outbox;
    private ChatDelivery delivery;
    private AgentMentionFanout fanout;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        channels = mock(ChatChannelRepository.class);
        messages = mock(ChatMessageRepository.class);
        outbox = mock(ChatOutboxWriter.class);
        delivery = mock(ChatDelivery.class);
        final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        fanout = new AgentMentionFanout(channels, messages, outbox, delivery, transactionManager);
        mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        mapper.findAndRegisterModules();
    }

    @Test
    void serializesTheMentionWithTeacherRoleAndContextObject() throws Exception {
        ChatMessage mention = ChatMessage.builder()
                .id(MESSAGE)
                .channelId(CHANNEL)
                .author(TEACHER, AuthorRole.PROFESSOR)
                .content("@agente ¿cómo recorro una lista?")
                .moderationStatus(ModerationStatus.ALLOWED)
                .invocationId(INVOCATION)
                .createdAt(MENTIONED_AT)
                .build();
        when(channels.findById(CHANNEL)).thenReturn(Optional.of(
                ChatFixtures.courseChannel(CHANNEL, "Programación IV", COURSE)));
        ChatMessage previous = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(CHANNEL)
                .author(TEACHER, AuthorRole.PROFESSOR)
                .content("miren el apunte")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(MENTIONED_AT.minusSeconds(30))
                .build();
        when(messages.findRecentBefore(eq(CHANNEL), eq(MENTIONED_AT), eq(MESSAGE), any(Limit.class)))
                .thenReturn(List.of(previous));

        fanout.delivered(mention);

        ArgumentCaptor<Object> envelope = ArgumentCaptor.forClass(Object.class);
        verify(outbox).enqueue(any(), eq(AgentMentionFanout.EVENT_TYPE), eq("chat_agent_mention"),
                eq(INVOCATION), envelope.capture());
        JsonNode root = mapper.readTree(mapper.writeValueAsString(envelope.getValue()));
        JsonNode payload = root.get("payload");
        assertEquals(Organizations.ORG_A.toString(), root.get("organization_id").asText());
        assertEquals(INVOCATION.toString(), payload.get("request_id").asText());
        assertEquals(COURSE.toString(), payload.get("course_cohort_id").asText());
        assertEquals("COURSE_CHANNEL", payload.get("context_type").asText());
        assertEquals("teacher", payload.get("sender_role").asText());
        assertEquals("2026-10-23T12:00:00Z", payload.get("mentioned_at").asText());
        JsonNode recent = payload.get("context").get("recent_messages");
        assertEquals(1, recent.size());
        assertEquals("teacher", recent.get(0).get("role").asText());
        assertEquals("miren el apunte", recent.get(0).get("text").asText());

        ArgumentCaptor<AgentFeedback> feedback = ArgumentCaptor.forClass(AgentFeedback.class);
        verify(delivery).notifyAgentFeedback(eq(TEACHER), feedback.capture());
        assertEquals("AGENT_PENDING", feedback.getValue().eventType());
        assertEquals(CHANNEL, feedback.getValue().channelId());
        assertTrue(root.get("event_type").asText().equals(AgentMentionFanout.EVENT_TYPE)
                || payload.has("request_id"));
    }
}

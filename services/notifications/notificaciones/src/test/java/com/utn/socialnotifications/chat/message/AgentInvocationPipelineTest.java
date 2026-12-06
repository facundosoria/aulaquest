package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.message.thread.ThreadStage;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.service.AgentResponseService;
import com.utn.socialnotifications.chat.service.AgentResponseServiceImpl;
import com.utn.socialnotifications.chat.service.ChatMessageEventPublisher;
import com.utn.socialnotifications.chat.service.ConversationService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AgentInvocationPipelineTest {

    private static final UUID COURSE_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ROOM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID AGENT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final Instant NOW = Instant.parse("2026-10-19T10:00:00Z");

    private ConversationService conversations;
    private ModerationPort moderation;
    private MessageWriter writer;
    private ThreadStage thread;
    private MessageFanout fanout;
    private ChatMessageEventPublisher publisher;
    private AgentInvocationLimiter invocationLimiter;
    private SendMessageUseCase useCase;
    private AgentResponseService agentResponseService;

    @BeforeEach
    void setUp() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ChatMessageMentionRepository mentionRepository = mock(ChatMessageMentionRepository.class);
        conversations = mock(ConversationService.class);
        moderation = mock(ModerationPort.class);
        writer = mock(MessageWriter.class);
        thread = mock(ThreadStage.class);
        fanout = mock(MessageFanout.class);
        publisher = mock(ChatMessageEventPublisher.class);
        invocationLimiter = mock(AgentInvocationLimiter.class);

        when(moderation.moderate(any(), any(), any())).thenReturn(ModerationVerdict.PASS);
        when(thread.require(any(), any(), any(), any())).thenReturn(ThreadContext.empty());
        when(conversations.access(ROOM, SENDER)).thenReturn(groupRoom());
        when(conversations.access(ROOM, AGENT_ID)).thenReturn(groupRoom());
        when(writer.saveAgentAndFlush(any(ChatMessage.class))).thenAnswer(call -> call.getArgument(0));

        when(writer.write(any(NewMessage.class))).thenAnswer(call -> {
            NewMessage msg = call.getArgument(0);
            ChatMessage.Builder builder = ChatMessage.builder()
                    .id(msg.id())
                    .channelId(msg.channelId())
                    .author(msg.authorId(), AuthorRole.STUDENT)
                    .content(msg.content())
                    .moderationStatus(msg.status())
                    .retentionClass(msg.retentionClass() != null ? msg.retentionClass() : RetentionClass.SOCIAL)
                    .createdAt(msg.createdAt());
            if (msg.invocationId() != null) {
                builder.invocationId(msg.invocationId());
            }
            return builder.build();
        });

        ContentGate gate = new ContentGate(new TextOnlyFilter(), new RejectionMetrics(registry));
        SendPrecheck precheck = new SendPrecheck(authorId -> { }, conversations, new AuthorizationChain(List.of(ctx -> java.util.Optional.empty())));
        MessageNotifications notifications = new MessageNotifications(List.of(fanout), publisher,
                new ChatNotificationMetrics(registry), new MentionStage(mentionRepository));

        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        useCase = new SendMessageUseCase(precheck, gate, thread, moderation, writer, notifications, clock,
                invocationLimiter);
        agentResponseService = new AgentResponseServiceImpl(useCase);
    }

    @Test
    @DisplayName("CA1 & BR-01: Message with @agente in course group is classified as AI and gets an invocation_id")
    void messageWithAgentMentionInCourseGroupIsClassifiedAsAiWithInvocationId() {
        when(invocationLimiter.allowInvocation(ROOM, SENDER)).thenReturn(true);

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "@agente ¿cómo recorro una lista?"));

        assertEquals(RetentionClass.AI, sent.getRetentionClass());
        assertNotNull(sent.getInvocationId());

        ArgumentCaptor<NewMessage> captor = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(captor.capture());
        assertEquals(RetentionClass.AI, captor.getValue().retentionClass());
        assertNotNull(captor.getValue().invocationId());
    }

    @Test
    @DisplayName("CA2: Message without mention in course group remains SOCIAL with null invocation_id")
    void messageWithoutAgentMentionInCourseGroupRemainsSocial() {
        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "Hola a todos en el grupo"));

        assertEquals(RetentionClass.SOCIAL, sent.getRetentionClass());
        assertNull(sent.getInvocationId());

        ArgumentCaptor<NewMessage> captor = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(captor.capture());
        assertNull(captor.getValue().retentionClass());
        assertNull(captor.getValue().invocationId());
    }

    @Test
    @DisplayName("BR-03: Message with @agente rejected by invocation limit is not marked as AI, remains SOCIAL")
    void messageWithAgentMentionRejectedByInvocationLimitRemainsSocial() {
        when(invocationLimiter.allowInvocation(ROOM, SENDER)).thenReturn(false);

        ChatMessage sent = useCase.send(new SendMessageCommand(ROOM, SENDER, "@agente ayuda por favor"));

        assertEquals(RetentionClass.SOCIAL, sent.getRetentionClass());
        assertNull(sent.getInvocationId());

        ArgumentCaptor<NewMessage> captor = ArgumentCaptor.forClass(NewMessage.class);
        verify(writer).write(captor.capture());
        assertNull(captor.getValue().retentionClass());
        assertNull(captor.getValue().invocationId());
    }

    @Test
    @DisplayName("BR-02: Invocation and agent response form a unit sharing the same invocation_id and AI class")
    void invocationAndAgentResponseShareInvocationIdAndAiClass() {
        when(invocationLimiter.allowInvocation(ROOM, SENDER)).thenReturn(true);

        ChatMessage studentPrompt = useCase.send(new SendMessageCommand(ROOM, SENDER, "@agente explicame recursión"));
        UUID invocationId = studentPrompt.getInvocationId();
        assertNotNull(invocationId);
        assertEquals(RetentionClass.AI, studentPrompt.getRetentionClass());
        when(writer.findById(studentPrompt.getId())).thenReturn(java.util.Optional.of(studentPrompt));

        ChatMessage agentReply = agentResponseService.persistResponse(
                ROOM, AGENT_ID, "La recursión es una función que se llama a sí misma...",
                invocationId, studentPrompt.getId());

        assertEquals(RetentionClass.AI, agentReply.getRetentionClass());
        assertEquals(invocationId, agentReply.getInvocationId());
        assertEquals(AuthorRole.AGENT, agentReply.getAuthorRole());
        assertEquals(AuthorType.AGENT, agentReply.getAuthorType());
        assertEquals(studentPrompt.getId(), agentReply.getParentMessageId());
    }

    private static ConversationResponse groupRoom() {
        return new ConversationResponse(ROOM, RoomKind.GROUP, COURSE_ID, RoomAccess.OPEN, true, null, List.of(SENDER));
    }
}

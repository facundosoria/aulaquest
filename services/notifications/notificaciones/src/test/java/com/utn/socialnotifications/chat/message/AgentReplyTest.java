package com.utn.socialnotifications.chat.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.AgentMentionResolvedPayload.AgentCitation;
import com.utn.socialnotifications.chat.message.thread.ThreadStage;
import com.utn.socialnotifications.chat.metrics.ChatNotificationMetrics;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageCitation;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatMessageCitationRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.service.ChatMessageEventPublisher;
import com.utn.socialnotifications.chat.service.ConversationService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** The course agent's answer: where it may be posted, what it may say and which sources it keeps. */
class AgentReplyTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID ROOM = UUID.randomUUID();
    private static final UUID AGENT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final ConversationService conversations = mock(ConversationService.class);
    private final MessageWriter writer = mock(MessageWriter.class);
    private final ChatMessageCitationRepository citations = mock(ChatMessageCitationRepository.class);
    private SendMessageUseCase useCase;

    @BeforeEach
    void setUp() {
        final SimpleMeterRegistry registry = new SimpleMeterRegistry();
        final ContentGate gate = new ContentGate(new TextOnlyFilter(), new RejectionMetrics(registry));
        final SendPrecheck precheck = new SendPrecheck(authorId -> { }, conversations,
                new AuthorizationChain(List.of(context -> Optional.empty())));
        final MessageNotifications notifications = new MessageNotifications(List.of(mock(MessageFanout.class)),
                mock(ChatMessageEventPublisher.class), new ChatNotificationMetrics(registry),
                new MentionStage(mock(ChatMessageMentionRepository.class)));
        useCase = new SendMessageUseCase(precheck, gate, mock(ThreadStage.class), mock(ModerationPort.class), writer,
                notifications, Clock.fixed(NOW, ZoneOffset.UTC), mock(AgentInvocationLimiter.class), AGENT,
                citations);
        when(conversations.access(ROOM, AGENT)).thenReturn(room(RoomAccess.OPEN));
        when(writer.saveAgentAndFlush(any(ChatMessage.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void aStandaloneAnswerIsPostedUnderTheAgent() {
        final ChatMessage answer = useCase.postAgentReply(ROOM, null, UUID.randomUUID(), "Respuesta");

        assertThat(answer.getAuthorId()).isEqualTo(AGENT);
        assertThat(answer.getParentMessageId()).isNull();
        verify(citations, never()).save(any());
    }

    @Test
    void onlyNamedCitationsWithTextAreKeptInOrderAndTrimmed() {
        final UUID document = UUID.randomUUID();
        final List<AgentCitation> sources = Arrays.asList(
                new AgentCitation(document, "  Apunte.pdf ", 3, -1, "fragmento"),
                null,
                new AgentCitation(null, " ", 1, 1, "sin nombre"),
                new AgentCitation(null, "Notas", null, 2, " "),
                new AgentCitation(null, "x".repeat(600), null, null, "y".repeat(400)));

        final ChatMessage answer = useCase.postAgentReply(ROOM, null, UUID.randomUUID(), "Respuesta", sources);

        final ArgumentCaptor<ChatMessageCitation> saved = ArgumentCaptor.forClass(ChatMessageCitation.class);
        verify(citations, times(2)).save(saved.capture());
        final ChatMessageCitation first = saved.getAllValues().get(0);
        assertThat(first.getMessageId()).isEqualTo(answer.getId());
        assertThat(first.getPosition()).isZero();
        assertThat(first.getDocumentName()).isEqualTo("Apunte.pdf");
        assertThat(first.getPageNumber()).isEqualTo(3);
        assertThat(first.getChunkIndex()).isNull();
        final ChatMessageCitation second = saved.getAllValues().get(1);
        assertThat(second.getPosition()).isEqualTo(1);
        assertThat(second.getDocumentName()).hasSize(500);
        assertThat(second.getExcerpt()).hasSize(300);
    }

    @Test
    void anEmptyOrTooLongAnswerIsRejected() {
        assertThrows(ContentRejectedException.class,
                () -> useCase.postAgentReply(ROOM, null, UUID.randomUUID(), " "));
        assertThrows(ContentRejectedException.class,
                () -> useCase.postAgentReply(ROOM, null, UUID.randomUUID(), "x".repeat(2001)));
    }

    @Test
    void anArchivedOrClosedRoomTakesNoAnswer() {
        when(conversations.access(ROOM, AGENT)).thenReturn(room(RoomAccess.HIDDEN));
        assertThrows(SendDeniedException.class, () -> useCase.postAgentReply(ROOM, null, UUID.randomUUID(), "Hola"));

        when(conversations.access(ROOM, AGENT)).thenReturn(room(RoomAccess.CLOSED));
        assertThrows(SendDeniedException.class, () -> useCase.postAgentReply(ROOM, null, UUID.randomUUID(), "Hola"));
    }

    @Test
    void anAnswerToAMessageThatIsNotShownIsRefused() {
        final UUID parent = UUID.randomUUID();
        when(writer.findById(parent)).thenReturn(Optional.of(ChatMessage.builder().id(parent).channelId(ROOM)
                .author(UUID.randomUUID(), AuthorRole.STUDENT).content("@agente").retentionClass(RetentionClass.SOCIAL)
                .moderationStatus(ModerationStatus.BLOCKED).createdAt(NOW).build()));

        assertThrows(SendDeniedException.class, () -> useCase.postAgentReply(ROOM, parent, UUID.randomUUID(), "Hola"));
    }

    private static ConversationResponse room(final RoomAccess access) {
        return new ConversationResponse(ROOM, RoomKind.GROUP, COURSE, access, true, null, List.of());
    }
}

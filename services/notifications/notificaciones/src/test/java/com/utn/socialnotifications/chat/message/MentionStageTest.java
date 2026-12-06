package com.utn.socialnotifications.chat.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.ChatMessageMention;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MentionStageTest {

    private static final UUID ROOM = UUID.randomUUID();
    private static final UUID ANA = UUID.randomUUID();
    private static final UUID BRUNO = UUID.randomUUID();
    private static final UUID CARLA = UUID.randomUUID();
    private static final UUID STRANGER = UUID.randomUUID();

    private ChatMessageMentionRepository mentions;
    private MentionStage stage;

    @BeforeEach
    void setUp() {
        mentions = mock(ChatMessageMentionRepository.class);
        stage = new MentionStage(mentions);
    }

    @Test
    void keepsTheMembersOfAGroupInTheOrderTheyWerePicked() {
        List<UUID> kept = stage.resolve(group(), command(List.of(CARLA, BRUNO)));

        assertEquals(List.of(CARLA, BRUNO), kept);
    }

    @Test
    void ignoresNonMembersTheSenderAndRepeats() {
        List<UUID> kept = stage.resolve(group(), command(List.of(BRUNO, STRANGER, ANA, BRUNO)));

        assertEquals(List.of(BRUNO), kept);
    }

    @Test
    void aDirectRoomMentionsNobodyBecauseTheAtIsPlainText() {
        ConversationResponse pair = new ConversationResponse(ROOM, RoomKind.STUDENT_PAIR, UUID.randomUUID(),
                RoomAccess.OPEN, true, null, List.of(ANA, BRUNO));

        assertThat(stage.resolve(pair, command(List.of(BRUNO)))).isEmpty();
    }

    @Test
    void refusesMoreMentionsThanOneMessageMay() {
        List<UUID> many = new ArrayList<>(IntStream.range(0, MentionStage.MAX_MENTIONS + 1)
                .mapToObj(index -> UUID.randomUUID()).toList());

        ContentRejectedException refused = assertThrows(ContentRejectedException.class,
                () -> stage.resolve(group(), command(many)));

        assertEquals(ContentRejection.TOO_MANY_MENTIONS, refused.reason());
    }

    @Test
    void theLimitCountsDistinctPeople() {
        List<UUID> repeated = IntStream.range(0, MentionStage.MAX_MENTIONS + 5).mapToObj(index -> BRUNO).toList();

        assertEquals(List.of(BRUNO), stage.resolve(group(), command(repeated)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void recordsOneRowPerPersonMentioned() {
        UUID messageId = UUID.randomUUID();

        stage.record(messageId, List.of(BRUNO, CARLA));

        ArgumentCaptor<List<ChatMessageMention>> saved = ArgumentCaptor.forClass(List.class);
        verify(mentions).saveAll(saved.capture());
        assertThat(saved.getValue()).extracting(ChatMessageMention::getMessageId).containsOnly(messageId);
        assertThat(saved.getValue()).extracting(ChatMessageMention::getMentionedUserId)
                .containsExactly(BRUNO, CARLA);
    }

    @Test
    void recordsNothingWhenNobodyIsMentioned() {
        stage.record(UUID.randomUUID(), List.of());

        verify(mentions, never()).saveAll(any());
    }

    private static ConversationResponse group() {
        return new ConversationResponse(ROOM, RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN, true, null,
                List.of(ANA, BRUNO, CARLA));
    }

    private static SendMessageCommand command(final List<UUID> mentioned) {
        return new SendMessageCommand(ROOM, ANA, "hola", null, null, null, mentioned);
    }
}

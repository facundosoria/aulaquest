package com.utn.socialnotifications.chat.request;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.DenialReason;
import com.utn.socialnotifications.chat.message.SendContext;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MessageRequestRuleTest {

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID channel = UUID.randomUUID();

    private MessageRequestRepository requests;
    private MessageRequestRule rule;

    @BeforeEach
    void setUp() {
        requests = mock(MessageRequestRepository.class);
        rule = new MessageRequestRule(requests);
    }

    @Test
    void otherRoomsAreNotItsBusiness() {
        assertEquals(Optional.empty(), rule.check(context(RoomKind.GROUP, ana)));
        verifyNoInteractions(requests);
    }

    @Test
    void theRequesterWritesTheFirstMessage() {
        when(requests.findByChannelId(channel)).thenReturn(Optional.of(request()));

        assertEquals(Optional.empty(), rule.check(context(RoomKind.DIRECT, ana)));
    }

    @Test
    void aSecondMessageWaitsForTheAnswer() {
        final MessageRequest request = request();
        request.attachFirstMessage(UUID.randomUUID());
        when(requests.findByChannelId(channel)).thenReturn(Optional.of(request));

        assertEquals(Optional.of(DenialReason.REQUEST_PENDING), rule.check(context(RoomKind.DIRECT, ana)));
    }

    @Test
    void aDeclinedRequestRefusesAsDeclined() {
        final MessageRequest request = request();
        request.attachFirstMessage(UUID.randomUUID());
        request.decline(Instant.now());
        when(requests.findByChannelId(channel)).thenReturn(Optional.of(request));

        assertEquals(Optional.of(DenialReason.REQUEST_DECLINED), rule.check(context(RoomKind.DIRECT, ana)));
    }

    @Test
    void anAcceptedRoomLetsBothWrite() {
        final MessageRequest request = request();
        request.attachFirstMessage(UUID.randomUUID());
        request.accept(Instant.now());
        when(requests.findByChannelId(channel)).thenReturn(Optional.of(request));

        assertEquals(Optional.empty(), rule.check(context(RoomKind.DIRECT, ana)));
        assertEquals(Optional.empty(), rule.check(context(RoomKind.DIRECT, bruno)));
    }

    @Test
    void aDirectRoomWithoutARequestIsNotAConversation() {
        when(requests.findByChannelId(channel)).thenReturn(Optional.empty());

        assertEquals(Optional.of(DenialReason.NOT_ALLOWED), rule.check(context(RoomKind.DIRECT, ana)));
    }

    private MessageRequest request() {
        return new MessageRequest(UUID.randomUUID(), channel, ana, bruno, MessageRequestFolder.INBOX,
                Instant.parse("2026-10-22T10:00:00Z"));
    }

    private SendContext context(final RoomKind kind, final UUID sender) {
        final ConversationResponse room = new ConversationResponse(channel, kind, null, RoomAccess.OPEN, true, null,
                List.of(ana, bruno), false, List.of());
        return new SendContext(sender, room);
    }
}

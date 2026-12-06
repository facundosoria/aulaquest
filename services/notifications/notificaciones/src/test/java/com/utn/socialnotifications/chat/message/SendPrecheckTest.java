package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.message.ratelimit.SendRateLimiter;
import com.utn.socialnotifications.chat.service.ConversationService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class SendPrecheckTest {

    private static final UUID ROOM = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID SENDER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    private SendRateLimiter limiter;
    private ConversationService conversations;

    @BeforeEach
    void setUp() {
        limiter = mock(SendRateLimiter.class);
        conversations = mock(ConversationService.class);
        when(conversations.access(ROOM, SENDER)).thenReturn(new ConversationResponse(
                ROOM, RoomKind.GROUP, UUID.randomUUID(), RoomAccess.OPEN, true, null, List.of(SENDER)));
    }

    @Test
    void theLimitIsAskedFirstThenTheRoomThenTheRules() {
        AuthorizationRule rule = mock(AuthorizationRule.class);
        when(rule.check(any())).thenReturn(Optional.empty());
        SendPrecheck precheck = new SendPrecheck(limiter, conversations, new AuthorizationChain(List.of(rule)));

        ConversationResponse room = precheck.require(ROOM, SENDER);

        InOrder order = inOrder(limiter, conversations, rule);
        order.verify(limiter).acquire(SENDER);
        order.verify(conversations).access(ROOM, SENDER);
        order.verify(rule).check(any());
        assertEquals(RoomKind.GROUP, room.kind());
    }

    @Test
    void aSenderOverTheLimitNeverReachesTheRoomRulesNorTheAuthorizationChain() {
        AuthorizationRule rule = mock(AuthorizationRule.class);
        doThrow(new RateLimitedException(7)).when(limiter).acquire(SENDER);
        SendPrecheck precheck = new SendPrecheck(limiter, conversations, new AuthorizationChain(List.of(rule)));

        RateLimitedException limited = assertThrows(RateLimitedException.class,
                () -> precheck.require(ROOM, SENDER));

        assertEquals(7, limited.retryAfterSeconds());
        verifyNoInteractions(conversations, rule);
    }

    @Test
    void aRefusingRuleStopsTheSend() {
        SendPrecheck precheck = new SendPrecheck(limiter, conversations,
                new AuthorizationChain(List.of(ctx -> Optional.of(DenialReason.NOT_A_MEMBER))));

        SendDeniedException denied = assertThrows(SendDeniedException.class,
                () -> precheck.require(ROOM, SENDER));

        assertEquals(DenialReason.NOT_A_MEMBER, denied.reason());
    }
}
